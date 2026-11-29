"""Establish physical correspondence from printed coordinates and still-export geometry."""

from collections import defaultdict
from dataclasses import dataclass
from functools import lru_cache
from itertools import combinations, permutations, product
import json
import math
from pathlib import Path
import re

MIN_MARKER_PX = 40.0
SIDE_ERROR_PX = 1.5  # rasterized outline and rounded report coordinates
METHOD = "still-overlay-projective-v2"
DIRECT_ASSIGNMENT_LIMIT = 120
GATE_TYPES = ("AND", "OR", "NOT", "NAND", "NOR", "XOR")
# DICT_4X4_50, the first six canonical payloads of OpenCV DICT_4X4_1000_BYTES.
# https://github.com/opencv/opencv/blob/4.12.0/modules/objdetect/src/aruco/predefined_dictionaries.hpp#L4114
MARKER_CODES = (0xB532, 0x0F9A, 0x332D, 0x9946, 0x549E, 0x79CD)
NUMBER = r"-?\d+(?:\.\d+)?"
MARKER_LINE = re.compile(rf"\s*marker id (\d+) \([^)]+\): centre \(({NUMBER}), ({NUMBER})\), side ({NUMBER}) px")
PORT_LINE = re.compile(rf"\s*(\S+) \((IN|OUT)\), free end at \(({NUMBER}), ({NUMBER})\)")
FRAME_LINE = re.compile(r"detection frame size: (\d+) x (\d+) px")
COUNT_LINE = re.compile(r"markers: (\d+), .*")


class InsufficientGeometry(ValueError):
    """Evidence does not establish a unique, reliable physical mapping."""


def center(points):
    return tuple(sum(axis) / len(points) for axis in zip(*points))


def vector(a, b):
    return b[0] - a[0], b[1] - a[1]


def cross(a, b):
    return a[0] * b[1] - a[1] * b[0]


def dot(a, b):
    return a[0] * b[0] + a[1] * b[1]


def move(point, axis, amount):
    return point[0] + axis[0] * amount, point[1] + axis[1] * amount


def unit(direction):
    length = math.hypot(*direction)
    if length < 1e-8:
        raise InsufficientGeometry("Degenerate marker edge")
    return direction[0] / length, direction[1] / length


def side_lengths(quad):
    return tuple(math.dist(a, b) for a, b in zip(quad, quad[1:] + quad[:1]))


@dataclass(frozen=True)
class Projection:
    coefficients: tuple
    source_center: tuple
    source_scale: float
    image_center: tuple
    image_scale: float

    def normalized(self, point):
        x, y = vector(self.source_center, point)
        return x / self.source_scale, y / self.source_scale

    def denominator(self, point):
        x, y = self.normalized(point)
        g, h = self.coefficients[6:]
        return g * x + h * y + 1

    def __call__(self, point):
        x, y = self.normalized(point)
        a, b, c, d, e, f, _, _ = self.coefficients
        w = self.denominator(point)
        if abs(w) < 1e-6:
            raise InsufficientGeometry("Projection reaches its horizon")
        return (self.image_center[0] + self.image_scale * (a*x + b*y + c) / w,
                self.image_center[1] + self.image_scale * (d*x + e*y + f) / w)


def solve(matrix):
    """Eliminate an 8-variable linear system with scaled coordinates and pivoting."""
    for i in range(8):
        pivot = max(range(i, 8), key=lambda j: abs(matrix[j][i]))
        matrix[i], matrix[pivot] = matrix[pivot], matrix[i]
        value = matrix[i][i]
        if abs(value) < 1e-9:
            raise InsufficientGeometry("Marker geometry does not constrain the projection")
        matrix[i] = [x / value for x in matrix[i]]
        for j, row in enumerate(matrix):
            if i != j and row[i] != 0:
                matrix[j] = [x - row[i] * y for x, y in zip(row, matrix[i])]
    return tuple(row[-1] for row in matrix)


def fit_projection(reference, image):
    src_center, dst_center = center(reference), center(image)
    src_scale = max(math.dist(src_center, p) for p in reference)
    dst_scale = max(math.dist(dst_center, p) for p in image)
    if min(src_scale, dst_scale) < 1e-6:
        raise InsufficientGeometry("Marker corners collapse to a point")
    rows = []
    for (px, py), (qx, qy) in zip(reference, image):
        x, y = (px-src_center[0])/src_scale, (py-src_center[1])/src_scale
        u, v = (qx-dst_center[0])/dst_scale, (qy-dst_center[1])/dst_scale
        rows.extend(((x,y,1,0,0,0,-u*x,-u*y,u), (0,0,0,x,y,1,-v*x,-v*y,v)))
    columns = list(zip(*rows))
    normal = [[dot_all(column, other) for other in columns] for column in columns[:8]]
    return Projection(solve(normal), src_center, src_scale, dst_center, dst_scale)


def dot_all(a, b):
    return sum(x*y for x, y in zip(a, b))


def parse_detection(report):
    still = report.split("== STILL", 1)
    if len(still) != 2:
        raise InsufficientGeometry("The still-detection report section is missing")
    still = still[1].split("== LIVE FRAME", 1)[0]
    marker_section, _, graph = still.partition("== GRAPH")
    size, count, markers = None, None, []
    for line in marker_section.splitlines():
        if match := FRAME_LINE.fullmatch(line):
            size = tuple(map(int, match.groups()))
        if match := COUNT_LINE.fullmatch(line):
            count = int(match[1])
        if match := MARKER_LINE.fullmatch(line):
            markers.append((int(match[1]), (float(match[2]), float(match[3])), float(match[4])))
    ports = {}
    port_section = graph.partition("\nCircuit ports:\n")[2].partition("\nALL issues")[0]
    for line in port_section.splitlines():
        if match := PORT_LINE.fullmatch(line):
            name = "PORT:" + match[1]
            if name in ports:
                raise InsufficientGeometry("A port has multiple reported physical endpoints")
            ports[name] = (float(match[3]), float(match[4]))
    if not size or not count or count != len(markers) or count > 8:
        raise InsufficientGeometry("The report does not provide a complete set of still marker positions")
    if any(not (0 <= x < size[0] and 0 <= y < size[1] and 5 <= side <= max(size))
           for _, (x,y), side in markers):
        raise InsufficientGeometry("A reported marker is outside the still image or has an invalid size")
    return size, markers, ports


def hull(points):
    def half(sequence):
        result = []
        for p in sequence:
            while len(result) >= 2 and cross(vector(result[-2], result[-1]), vector(result[-1], p)) <= 0:
                result.pop()
            result.append(p)
        return result
    points = sorted(set(points))
    return half(points)[:-1] + half(reversed(points))[:-1]


def overlay_outline(image, raw, marker_center, reported_side):
    """Recover the centerlines of the green detector outline drawn in DebugExport.kt."""
    width, height, pixels = image
    radius = 0.88 * reported_side + 5
    cx, cy = marker_center
    points, extremes = [], []
    for y in range(max(0, int(cy-radius)), min(height, math.ceil(cy+radius))):
        row = []
        for x in range(max(0, int(cx-radius)), min(width, math.ceil(cx+radius))):
            offset = 3 * (y * width + x)
            r, g, b = pixels[offset:offset+3]
            if r <= 16 and g >= 247 and b <= 16 and raw[offset:offset+3] != pixels[offset:offset+3]:
                row.append((x + 0.5, y + 0.5))
        if row:
            points.extend(row)
            extremes.extend((row[0], row[-1]))
    polygon = hull(extremes)
    if len(polygon) < 4:
        raise InsufficientGeometry("Marker outline is absent or incomplete")
    while len(polygon) > 4:
        n = len(polygon)
        i = min(range(n), key=lambda j: abs(cross(vector(polygon[j-1], polygon[j]),
                                                   vector(polygon[j], polygon[(j+1)%n]))))
        del polygon[i]

    fitted = []
    stroke = 1.5 * max(1.5, width / 800, height / 800)
    for a, b in zip(polygon, polygon[1:] + polygon[:1]):
        axis = unit(vector(a, b))
        normal = (-axis[1], axis[0])
        length = math.dist(a,b)
        margin = max(0.85 * stroke, 0.055 * length)
        candidates = [(dot(vector(a, p), axis), dot(vector(a, p), normal)) for p in points]
        candidates = [(x,y) for x,y in candidates
                      if margin < x < length-margin and abs(y) < stroke+1.5]
        samples = [(x,y) for x,y in candidates if 0.16*length < x < 0.84*length]

        def coverage(positions):
            return max(positions) - min(positions) if positions else 0.0

        if len(samples) < 8 or coverage([x for x,_ in samples]) < 0.50*length:
            # A port label can obscure the middle. Two widely separated visible
            # ends still constrain the line, without inferring it from wiring.
            if len(candidates) < 8 or coverage([x for x,_ in candidates]) < 0.70*length:
                raise InsufficientGeometry("A detector outline side lacks sufficient coverage")
            samples = candidates
        mx, my = center(samples)
        slope = sum((x-mx)*(y-my) for x,y in samples) / sum((x-mx)**2 for x,_ in samples)
        rms = math.sqrt(sum((y-my-slope*(x-mx))**2 for x,y in samples)/len(samples))
        if abs(slope) > 0.12 or rms > 0.55*stroke + 0.5:
            raise InsufficientGeometry("Marker outline contains inconsistent line pixels")
        origin = move(move(a, axis, mx), normal, my)
        direction = move(axis, normal, slope)
        fitted.append((origin, direction))

    corners = []
    for i, (origin, direction) in enumerate(fitted):
        other, prior = fitted[i-1]
        divisor = cross(direction, prior)
        if abs(divisor) < 0.25:
            raise InsufficientGeometry("Detector outline sides are nearly parallel at a corner")
        corners.append(move(origin, direction, cross(vector(origin, other), prior)/divisor))
    sides = side_lengths(corners)
    slack = max(1.7, 0.025 * reported_side)
    if (math.dist(center(corners), marker_center) > slack
            or abs(sum(sides)/4 - reported_side) > slack):
        raise InsufficientGeometry("Recovered outline disagrees with the reported marker centre or mean side")
    return tuple(corners)


def decode_orientation(gray, width, height, corners):
    """Read six-by-six cell centres using the detector outline, with no wire processing."""
    source = ((0,0), (6,0), (6,6), (0,6))
    projection = fit_projection(source, corners)
    cells = []
    for row in range(6):
        for col in range(6):
            x, y = projection((col+0.5, row+0.5))
            if not (0 <= x < width and 0 <= y < height):
                raise InsufficientGeometry("Marker cells are outside the still image")
            cells.append(gray[int(y)*width+int(x)])
    border_high = max(cells[r*6+c] for r in range(6) for c in range(6) if r in (0,5) or c in (0,5))
    threshold = (max(cells)+border_high)/2
    if max(cells)-border_high < 45:
        raise InsufficientGeometry("The marker payload has insufficient contrast")
    bits = tuple(cells[r*6+c] > threshold for r in range(1,5) for c in range(1,5))
    matches = []
    for quarter in range(4):
        code = sum(int(bit) << (15-i) for i,bit in enumerate(bits))
        if code in MARKER_CODES:
            matches.append((MARKER_CODES.index(code), corners[quarter:] + corners[:quarter]))
        bits = tuple(bits[x*4+3-y] for y in range(4) for x in range(4))
    if len(matches) != 1:
        raise InsufficientGeometry("The marker payload did not establish a unique printed ID and orientation")
    return matches[0]


def load_images(folder, size):
    try:
        import pymupdf
    except ImportError as error:
        raise InsufficientGeometry("PyMuPDF is unavailable for reading the still PNGs") from error

    def pixmap(name):
        path = folder / name
        if not path.is_file():
            raise InsufficientGeometry(f"{name} is missing")
        image = pymupdf.Pixmap(str(path))
        if (image.width, image.height) != size:
            raise InsufficientGeometry(f"{name} dimensions differ from the detection frame")
        if image.alpha:
            image = pymupdf.Pixmap(image, 0)
        return image

    raw, overlay = pixmap("still_raw.png"), pixmap("still_overlay.png")
    rgb = pymupdf.Pixmap(pymupdf.csRGB, overlay).samples if overlay.n != 3 else overlay.samples
    raw_rgb = pymupdf.Pixmap(pymupdf.csRGB, raw).samples if raw.n != 3 else raw.samples
    gray = pymupdf.Pixmap(pymupdf.csGRAY, raw).samples if raw.n != 1 else raw.samples
    return (*size, rgb), raw_rgb, gray


@dataclass(frozen=True)
class ObservedMarker:
    reported_id: int
    reported_center: tuple
    reported_side: float
    corners: tuple
    printed_id: int

    def audit(self):
        dx, dy = vector(*self.corners[:2])
        return {"reported_id": self.reported_id, "printed_id": self.printed_id,
                "reported_center_px": self.reported_center, "reported_mean_side_px": self.reported_side,
                "corners_tl_tr_br_bl_px": self.corners, "side_lengths_px": side_lengths(self.corners),
                "clockwise_deg": math.degrees(math.atan2(dy, dx))}


def printed_corners(gate):
    cx, cy = gate["center"]
    side = gate["side"]
    angle = math.radians(gate["clockwise_deg"])
    if side <= 0 or not all(math.isfinite(x) for x in (cx, cy, side, angle)):
        raise InsufficientGeometry("The reference has invalid marker geometry")
    cs, sn = math.cos(angle), math.sin(angle)
    return tuple((cx + side*(x*cs-y*sn), cy + side*(x*sn+y*cs))
                 for x, y in ((-.5,-.5), (.5,-.5), (.5,.5), (-.5,.5)))


def bind_ir_nodes(markers, nodes):
    """Resolve the numbering rule from GateLibrary.kt without consulting IR edges."""
    if any(not 0 <= m.reported_id < len(GATE_TYPES) for m in markers):
        raise InsufficientGeometry("The report includes an unapproved marker ID")
    if len(markers) == 1:
        order = [0]
    else:
        directions = [unit(vector(*m.corners[:2])) for m in markers]
        angle_error = math.atan2(2*SIDE_ERROR_PX, min(side_lengths(m.corners)[0] for m in markers))
        # If every orientation is securely in the same 45-degree cluster, the
        # app's choice of a consensus seed has no effect on the board direction.
        if any(dot(a,b) <= math.cos(math.pi/4-2*angle_error) for a in directions for b in directions):
            raise InsufficientGeometry("Marker orientation consensus is insufficient to recover gate numbering")
        axis = unit(center(directions))
        down = (-axis[1], axis[0])
        points = [m.reported_center for m in markers]
        along = [dot(p, axis) for p in points]
        across = [dot(p, down) for p in points]
        ids = sorted(range(len(markers)), key=along.__getitem__)
        split = 0.30 * sorted(m.reported_side for m in markers)[len(markers)//2]
        order = []
        cursor = 0

        def uncertainty(a, b):
            return math.dist(points[a], points[b]) * math.sin(angle_error) + 0.25

        while cursor < len(ids):
            end = cursor + 1
            first = ids[cursor]
            while end < len(ids):
                last = ids[end]
                delta = along[last] - along[first]
                if abs(delta-split) <= uncertainty(first,last):
                    raise InsufficientGeometry("Gate column numbering changes within coordinate uncertainty")
                if delta >= split:
                    # The app uses the first gate of the column as the anchor.
                    # Check every possible anchor before accepting its partition.
                    if any(along[last]-along[other]-split <= uncertainty(other,last)
                           for other in ids[cursor+1:end]):
                        raise InsufficientGeometry("The gate-column boundary depends on the uncertain anchor")
                    break
                end += 1
            column = sorted(ids[cursor:end], key=across.__getitem__)
            if any(across[b]-across[a] <= uncertainty(a,b) for a,b in zip(column, column[1:])):
                raise InsufficientGeometry("Gates in the same column cannot be ordered reliably")
            order.extend(column)
            cursor = end
    expected = {f"node_{i}": GATE_TYPES[markers[marker].reported_id] for i,marker in enumerate(order,1)}
    if expected != nodes:
        raise InsufficientGeometry("IR gate identifiers or types disagree with the marker numbering in the report")
    return {marker: f"node_{i}" for i,marker in enumerate(order,1)}


def projection_valid(model, points):
    # A planar view must stay on one side of the horizon across the whole layout.
    weights = [model.denominator(p) for p in points]
    if min(weights) <= 0 or min(weights) < 0.30 * max(weights):
        raise InsufficientGeometry("Perspective is too extreme to project the full reference reliably")


def marker_assignments(gates, markers, quads, bounded_points):
    printed, detected = defaultdict(list), defaultdict(list)
    for i, gate in enumerate(gates):
        printed[gate["marker_id"]].append(i)
    for i, marker in enumerate(markers):
        detected[marker.printed_id].append(i)
    if {code: len(group) for code, group in printed.items()} != {
            code: len(group) for code, group in detected.items()}:
        raise InsufficientGeometry("Printed marker IDs do not match those in the captured image")

    count = math.prod(math.factorial(len(group)) for group in printed.values())
    if count <= DIRECT_ASSIGNMENT_LIMIT:
        # Use every oriented marker in the fit when decoded IDs bound the
        # search. A two-marker seed can amplify pixel error far off its axis.
        groups = product(*(permutations(detected[code]) for code in printed))
        for assignment_groups in groups:
            assignment = [None] * len(gates)
            for indices, matched in zip(printed.values(), assignment_groups):
                for i, j in zip(indices, matched):
                    assignment[i] = j
            yield tuple(assignment)
        return

    centers = [gate["center"] for gate in gates]

    def spread(indices):
        a, b, c = (centers[i] for i in indices)
        return abs(cross(vector(a, b), vector(a, c))), min(math.dist(a, b), math.dist(a, c), math.dist(b, c))

    # When IDs repeat extensively, bound the search with three well-spread
    # landmarks. Even these seeds must pass the same all-marker check below.
    anchors = max(combinations(range(len(gates)), 3), key=spread)
    options = [detected[gate["marker_id"]] for gate in gates]
    for chosen in product(*(options[i] for i in anchors)):
        if len(set(chosen)) != len(anchors):
            continue
        try:
            model = fit_projection([p for i in anchors for p in quads[i]],
                                   [p for j in chosen for p in markers[j].corners])
            projection_valid(model, bounded_points)
            possible = []
            for quad, candidates in zip(quads, options):
                warped = [model(p) for p in quad]
                nearby = [j for j in candidates
                          if max(math.dist(a, b) for a, b in zip(warped, markers[j].corners))
                          <= max(4.0, 0.20 * markers[j].reported_side)]
                if len(nearby) != 1:
                    break
                possible.append(nearby[0])
            if len(set(possible)) == len(gates):
                yield tuple(possible)
        except InsufficientGeometry:
            continue


def fit_board(gates, markers, points):
    if len(gates) != len(markers) or not gates:
        raise InsufficientGeometry("Printed and detected gate counts differ")
    quads = [printed_corners(gate) for gate in gates]
    all_ref = [point for quad in quads for point in quad]
    bounded_points = all_ref + points
    checked = set()
    match = None
    for assignment in marker_assignments(gates, markers, quads, bounded_points):
        if assignment in checked:
            continue
        checked.add(assignment)
        observed = [point for index in assignment for point in markers[index].corners]
        try:
            model = fit_projection(all_ref, observed)
            projection_valid(model, bounded_points)
            errors = [math.dist(model(a), b) for a, b in zip(all_ref, observed)]
        except InsufficientGeometry:
            continue
        if any(max(errors[4*i:4*(i+1)]) > max(2.5, 0.09 * markers[j].reported_side)
               for i, j in enumerate(assignment)):
            continue
        if match is not None:
            raise InsufficientGeometry("Multiple gate correspondences fit the printed marker geometry")
        match = assignment, model, all_ref, observed, errors

    if match is None:
        raise InsufficientGeometry("No board projection consistently matches all oriented markers")
    return match


def endpoint_covariances(reference, observed, points, rms):
    """Propagate pixel-scale corner error to the projected endpoints."""
    variance = [[0.0, 0.0, 0.0] for _ in points]
    step = max(1.0, rms)
    for i, original in enumerate(observed):
        for axis in range(2):
            predictions = []
            for offset in (-step, step):
                perturbed = list(observed)
                perturbed[i] = tuple(v + (offset if k == axis else 0) for k,v in enumerate(original))
                model = fit_projection(reference, perturbed)
                projection_valid(model, points)
                predictions.append([model(p) for p in points])
            for values,a,b in zip(variance,*predictions):
                x,y = (b[0]-a[0])/2, (b[1]-a[1])/2
                values[0] += x*x
                values[1] += x*y
                values[2] += y*y
    return variance


def port_correspondence(ports, points, observed, model, variance, gates, size):
    """Match by locations only. Reported IN/OUT and wiring play no role."""
    mapping, details, issues = {}, {}, []
    if len(ports) != len(observed):
        issues.append("Printed and observed port counts differ")
    for port, point, (xx,xy,yy) in zip(ports, points, variance):
        name = port["id"]
        prediction = model(point)
        entry = {"reference_px": point, "projected_px": prediction, "projection_covariance_px2": (xx,xy,yy),
                 "implicit": bool(port.get("implicit"))}
        details[name] = entry
        if not observed:
            continue
        nearest = min(gates,key=lambda gate: math.dist(point,gate["center"]))
        # Estimate the local projected size of one marker at this endpoint.
        side = nearest["side"]
        local = min(math.dist(prediction, model(move(point, axis, side)))
                    for axis in ((1,0),(0,1)))
        ranked = sorted((math.dist(prediction,q), label, q) for label,q in observed.items())
        distance, label, location = ranked[0]
        mapping[name] = label
        entry.update({"candidate": label, "observed_px": location, "error_px": distance})
        if any(not -1 <= x <= bound for x,bound in zip(prediction,size)):
            issues.append(f"{name} projects outside the analyzed image")
        if any(not 0 <= x < bound for x,bound in zip(location,size)):
            issues.append(f"The observed endpoint for {name} is outside the analyzed image")
        if max(math.sqrt(xx), math.sqrt(yy)) > 0.26*local + 2:
            issues.append(f"The marker fit extrapolates too far to verify {name}")
        limit = max(6.0, (0.48 if port.get("implicit") else 0.29)*local)
        entry["allowed_error_px"] = limit
        if distance > limit:
            issues.append(f"{name} has no nearby endpoint within the location tolerance")
        margins = []
        for other_distance, other, other_point in ranked[1:]:
            separation = math.dist(location,other_point)
            if separation < 0.5:
                margins.append((other, 0.0, math.inf))
                continue
            vx,vy = unit(vector(location,other_point))
            sigma = math.sqrt(max(0.0, vx*vx*xx + 2*vx*vy*xy + vy*vy*yy))
            room = (other_distance**2-distance**2)/(2*separation)
            margins.append((other, room, 2*sigma + max(2.5,0.035*local)))
        if margins:
            competitor, room, required = min(margins,key=lambda m: m[1]-m[2])
            entry["nearest_boundary"] = {"competing_port": competitor, "distance_px": room,
                                         "required_margin_px": required if math.isfinite(required) else None}
            if room <= required:
                issues.append(f"The endpoint for {name} is ambiguous between {label} and {competitor}")
    if len(set(mapping.values())) != len(mapping):
        issues.append("Multiple printed ports select the same observed endpoint")
    return mapping, details, issues


def size_assessment(reported, measured, expected_count):
    minimum_mean = min((m[2] for m in reported), default=None)
    shortest = min((min(side_lengths(quad)) for quad in measured), default=None)
    complete = len(measured) == len(reported) == expected_count > 0
    status = "unverified"
    if (minimum_mean is not None and minimum_mean + 0.05 < MIN_MARKER_PX
            or shortest is not None and shortest + SIDE_ERROR_PX < MIN_MARKER_PX):
        status = "below_minimum"
    elif complete:
        status = ("meets_minimum" if shortest - SIDE_ERROR_PX >= MIN_MARKER_PX else "borderline")
    return {"status": status, "minimum_required_px": MIN_MARKER_PX, "shortest_detected_side_px": shortest,
            "outline_tolerance_px": SIDE_ERROR_PX, "smallest_reported_mean_px": minimum_mean,
            "complete_outlines": complete}


def inspect_geometry(gates, ports, nodes, port_names, folder, report):
    evidence = {"method": METHOD, "status": "insufficient", "proposed_map": {}, "complete_proposal": False,
                "reasons": [], "markers": [], "marker_size": size_assessment([], [], len(gates))}
    try:
        size, reported, observed_ports = parse_detection(report)
    except InsufficientGeometry as error:
        evidence["reasons"].append(str(error))
        return evidence
    evidence["image_size_px"] = size
    evidence["observed_external_endpoints_px"] = observed_ports
    evidence["marker_size"] = size_assessment(reported, [], len(gates))
    try:
        overlay, raw, gray = load_images(folder, size)
    except (RuntimeError, ValueError, OSError) as error:
        evidence["reasons"].append(str(error))
        return evidence

    outlines, markers = [], []
    for reported_id, location, side in reported:
        entry = {"reported_id": reported_id, "reported_center_px": location, "reported_mean_side_px": side}
        try:
            corners = overlay_outline(overlay, raw, location, side)
            outlines.append(corners)
            entry.update({"outline_px": corners, "side_lengths_px": side_lengths(corners)})
            printed_id, oriented = decode_orientation(gray, *size, corners)
            marker = ObservedMarker(reported_id, location, side, oriented, printed_id)
            entry.update(marker.audit())
            markers.append(marker)
        except InsufficientGeometry as error:
            entry["issue"] = str(error)
            evidence["reasons"].append(f"Marker near ({location[0]}, {location[1]}): {error}")
        evidence["markers"].append(entry)
    evidence["marker_size"] = size_assessment(reported, outlines, len(gates))
    if len(markers) != len(reported):
        return evidence

    try:
        points = [tuple(port.get("end") or port["anchor"]) for port in ports]
        assignment, model, reference, image, errors = fit_board(gates, markers, points)
        rms = math.sqrt(sum(e*e for e in errors) / len(errors))
        evidence["projection"] = {"matrix_normalized": [*model.coefficients, 1.0],
                                  "source_origin_px": model.source_center, "source_scale_px": model.source_scale,
                                  "image_origin_px": model.image_center, "image_scale_px": model.image_scale,
                                  "marker_corner_rms_px": rms, "max_marker_corner_error_px": max(errors)}
        ids = bind_ir_nodes(markers, nodes)
        gate_map = {gate["id"]: ids[i] for gate,i in zip(gates, assignment)}
        evidence["proposed_map"].update(gate_map)
        evidence["gates"] = {
            gate["id"]: {"observed_ir_id": ids[i], "observed_marker_index": i,
                         "reference_corners_px": printed_corners(gate),
                         "corner_residuals_px": errors[4*k:4*(k+1)],
                         "corner_residual_limit_px": max(2.5, 0.09*markers[i].reported_side)}
            for k,(gate,i) in enumerate(zip(gates, assignment))
        }
        if set(observed_ports) != set(port_names):
            raise InsufficientGeometry("IR port identifiers disagree with the reported endpoint identifiers")
        covariance = endpoint_covariances(reference, image, points, rms) if points else []
        port_map, details, issues = port_correspondence(ports, points, observed_ports, model, covariance, gates, size)
        evidence["ports"] = details
        evidence["proposed_map"].update(port_map)
        evidence["reasons"].extend(issues)
        evidence["complete_proposal"] = (len(port_map) == len(ports) == len(observed_ports)
                                         and len(set(port_map.values())) == len(ports))
        if evidence["complete_proposal"] and not issues:
            evidence["status"] = "matched"
    except (ValueError, TypeError, KeyError, IndexError) as error:
        evidence["reasons"].append(str(error))
    return evidence


@lru_cache(maxsize=80)
def _cached_geometry(ref_json, node_types, port_names, folder, report, image_version):
    reference = json.loads(ref_json)
    return inspect_geometry(reference["gates"], reference["ports"], dict(node_types), port_names, folder, report)


def capture_geometry(case, ir, folder, report):
    """Pass only geometry and vertex metadata to the mapper. IR edges are deliberately inaccessible."""
    nodes, ports = {}, []
    if isinstance(ir, dict):
        try:
            nodes = {node["id"]: node["type"] for node in ir.get("nodes", [])}
            ports = ["PORT:" + port["name"] for port in ir.get("ports", [])]
            if not all(isinstance(value, str) for pair in nodes.items() for value in pair):
                nodes = {}
        except (KeyError, TypeError):
            nodes, ports = {}, []
    versions = []
    for name in ("still_raw.png", "still_overlay.png"):
        path = folder / name
        version = path.stat() if path.is_file() else None
        versions.append((version.st_size, version.st_mtime_ns) if version else None)
    return _cached_geometry(json.dumps({"gates": case["gates"], "ports": case["ports"]}, sort_keys=True),
                            tuple(sorted(nodes.items())), tuple(sorted(ports)), folder, report, tuple(versions))
