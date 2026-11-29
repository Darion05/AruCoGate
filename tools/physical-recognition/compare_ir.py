"""Compare a printed reference graph with a device Circuit Graph IR v1 export."""

import argparse
from collections import Counter, defaultdict
from dataclasses import dataclass
import json
from pathlib import Path

from physical_mapping import capture_geometry

CORRECT = "correct"
INCORRECT = "incorrect"
MANUAL = "manual_review"
DETECTION_FAILURE = "detection_failure"
GATES = {"AND", "OR", "NOT", "NAND", "NOR", "XOR"}


@dataclass
class Graph:
    roles: dict
    edges: list  # (source vertex, terminal, target vertex, terminal, electrical net)


def read_json(path):
    with Path(path).open(encoding="utf-8-sig") as stream:
        return json.load(stream)


def physical_case(case):
    roles = {}
    for entry in case["gates"]:
        vertex = entry["id"]
        if vertex in roles or entry["type"] not in GATES:
            raise ValueError(f"Invalid reference gate {vertex}")
        roles[vertex] = ("gate", entry["type"])
    for entry in case["ports"]:
        vertex = entry["id"]
        if vertex in roles or entry["direction"] not in {"IN", "OUT"}:
            raise ValueError(f"Invalid reference port {vertex}")
        roles[vertex] = ("port", entry["direction"])
    used = set()
    net_ids = set()
    edges = []
    for net in case["nets"]:
        net_id = net["id"]
        if net_id in net_ids or not net["loads"] or len(net["drivers"]) > 1:
            raise ValueError(f"Invalid reference net {net_id}")
        net_ids.add(net_id)
        drivers, loads = ([], [])
        for field, pins, terminals in (("drivers", drivers, net["drivers"]),
                                       ("loads", loads, net["loads"])):
            for part in terminals:
                vertex, pin = part.rsplit(".", 1)
                role, label = roles[vertex]
                if role == "gate":
                    valid = {"Z"} if field == "drivers" else ({"A"} if label == "NOT" else {"A", "B"})
                else:
                    valid = ({"out"} if label == "IN" else set()) if field == "drivers" else (
                        {"in"} if label == "OUT" else set())
                if pin not in valid or part in used:
                    raise ValueError(f"Invalid or repeated reference terminal {part}")
                used.add(part)
                pins.append((vertex, pin))
        if not drivers and not any(concern["blocking"] for concern in case.get("concerns", [])):
            raise ValueError(f"Reference net {net_id} has no driver and no blocking concern")
        edges.extend((*source, *target, net_id) for source in drivers for target in loads)
    return Graph(roles, edges)


def device_graph(data):
    if type(data["irVersion"]) is not int or data["irVersion"] != 1:
        raise ValueError("Expected Circuit Graph IR v1")
    roles = {}
    for item in data["nodes"]:
        name, gate = item["id"], item["type"]
        if not isinstance(name, str) or not name or name in roles or name.startswith("PORT:"):
            raise ValueError(f"Invalid or duplicate gate ID {name!r}")
        if not isinstance(gate, str) or not gate:
            raise ValueError(f"Invalid gate type at {name}")
        roles[name] = ("gate", gate)
    for item in data["ports"]:
        name = item["name"]
        if not isinstance(name, str) or not name or f"PORT:{name}" in roles:
            raise ValueError(f"Invalid or duplicate port ID {name!r}")
        direction = item["direction"]
        if not isinstance(direction, str):
            raise ValueError(f"Invalid port direction at {name}")
        width = item["width"]
        label = direction if type(width) is int and width == 1 else f"{direction} width={width}"
        roles[f"PORT:{name}"] = ("port", label)
    edges = []
    for item in data["edges"]:
        src, pin, dst, target, net = (item[k] for k in
            ("sourceNodeId", "sourcePort", "targetNodeId", "targetPort", "signalName"))
        if not all(isinstance(part, str) and part for part in (src, pin, dst, target, net)):
            raise ValueError(f"Invalid edge values {item!r}")
        if src not in roles or dst not in roles:
            raise ValueError(f"Edge {src}.{pin} -> {dst}.{target} refers to an absent vertex")
        edges.append((src, pin, dst, target, net.casefold()))
    return Graph(roles, edges)


def signatures(graph):
    neighbors = defaultdict(list)
    pairs = defaultdict(Counter)
    for a, p, b, q, _ in graph.edges:
        neighbors[a].append(("out", p, q, graph.roles[b]))
        neighbors[b].append(("in", q, p, graph.roles[a]))
        pairs[a, b][p, q] += 1
    profiles = {vertex: (role, tuple(sorted(neighbors[vertex]))) for vertex, role in graph.roles.items()}
    return profiles, pairs


def network(graph, rename):
    groups = defaultdict(list)
    for a, p, b, q, net in graph.edges:
        groups[net].append((rename.get(a, a), p, rename.get(b, b), q))
    return Counter(tuple(sorted(edges)) for edges in groups.values())


def matching_maps(expected, actual):
    """Return up to two exact maps, plus topology-only evidence when net grouping differs."""
    ea, ep = signatures(expected)
    aa, ap = signatures(actual)
    if Counter(ea.values()) != Counter(aa.values()):
        return [], None, False
    expected_net = network(expected, {})
    options = {v: [w for w in aa if aa[w] == profile] for v, profile in ea.items()}
    order = sorted(ea, key=lambda v: (len(options[v]), -len(ea[v][1]), v))
    match = {}
    used = set()
    exact, topology_only = [], None
    visits = 0
    exhausted = True

    def search(index):
        nonlocal visits, topology_only, exhausted
        if len(exact) == 2 or not exhausted:
            return
        visits += 1
        if visits > 100_000:
            exhausted = False
            return
        if index == len(order):
            topology_only = topology_only or dict(match)
            if network(actual, {w: v for v, w in match.items()}) == expected_net:
                exact.append(dict(match))
            return
        v = order[index]
        for w in options[v]:
            if w in used or ep[v, v] != ap[w, w]:
                continue
            if any(ep[v, u] != ap[w, z] or ep[u, v] != ap[z, w] for u, z in match.items()):
                continue
            match[v] = w
            used.add(w)
            search(index + 1)
            used.remove(w)
            del match[v]
            if len(exact) == 2 or not exhausted:
                return

    search(0)
    return exact, topology_only, not exhausted


def vertex_guess(expected, actual):
    """Supply a diagnostic alignment only, never proof of physical correspondence."""
    ep, _ = signatures(expected)
    ap, _ = signatures(actual)
    available = set(actual.roles)
    pairs = {}
    for label in ("profile", "role", "kind"):
        for name, (kind, role) in expected.roles.items():
            if name in pairs:
                continue
            for other in sorted(available):
                if (label == "profile" and ep[name] == ap[other]
                        or label == "role" and (kind, role) == actual.roles[other]
                        or label == "kind" and kind == actual.roles[other][0]):
                    pairs[name] = other
                    available.remove(other)
                    break
    return pairs


def diagnostics(expected, actual, mapping):
    reverse = {actual_id: ref_id for ref_id, actual_id in mapping.items()}
    extra_names = {a: f"observed:{a}" for a in actual.roles if a not in reverse}
    renamed = {**extra_names, **reverse}
    differences = []
    for vertex, (kind, label) in expected.roles.items():
        if vertex not in mapping:
            differences.append(f"Missing {kind} {vertex} ({label})")
        elif actual.roles[mapping[vertex]][1] != label:
            property_name = "type" if kind == "gate" else "direction or width"
            differences.append(f"Wrong {kind} {property_name} at {vertex}: "
                               f"expected {label}, observed {actual.roles[mapping[vertex]][1]}")
    for vertex in extra_names:
        kind, label = actual.roles[vertex]
        differences.append(f"Extra {kind} {vertex} ({label})")
    left = Counter((a, p, b, q) for a, p, b, q, _ in expected.edges)
    right = Counter((renamed[a], p, renamed[b], q) for a, p, b, q, _ in actual.edges)

    def connection(edge):
        a, pin, b, target = edge
        return f"{a}.{pin} -> {b}.{target}"

    missing, extra = left - right, right - left
    for tag, entries in (("Missing", missing), ("Extra", extra)):
        for edge, count in sorted(entries.items()):
            suffix = f" ({count} occurrences)" if count > 1 else ""
            differences.append(f"{tag} connection {connection(edge)}{suffix}")
    for a, p, b, q in sorted(missing):
        alternatives = sorted((c, r, d, t) for c, r, d, t in extra
                              if (c, d) == (a, b) and (r, t) != (p, q))
        if alternatives:
            differences.append(f"Incorrect terminal association for {connection((a, p, b, q))}: "
                               + ", ".join(map(connection, alternatives)))
    common = left.keys() & right.keys()
    exp_groups = network(Graph(expected.roles, [e for e in expected.edges if e[:4] in common]), {})
    obs_edges = [(renamed[a], p, renamed[b], q, net) for a, p, b, q, net in actual.edges
                 if (renamed[a], p, renamed[b], q) in common]
    obs_groups = network(Graph(actual.roles, obs_edges), {})
    for tag, groups in (("Expected", exp_groups - obs_groups), ("Observed", obs_groups - exp_groups)):
        for group in sorted(groups):
            if len(group) > 1:
                differences.append(f"{tag} electrical net membership: " + ", ".join(map(connection, group)))
    def branch_shapes(edges):
        loads, outputs = Counter(), Counter()
        for a, p, dst, _ in edges.elements():
            loads[a, p] += 1
            if expected.roles.get(dst, ("", ""))[0] == "port" or dst.startswith("observed:PORT:"):
                outputs[a, p] += 1
        return {source: (count, outputs[source]) for source, count in loads.items()}

    before_branches, after_branches = branch_shapes(left), branch_shapes(right)
    for source in sorted(before_branches.keys() | after_branches.keys()):
        before, after = before_branches.get(source, (0, 0)), after_branches.get(source, (0, 0))
        if before != after and (max(before[0], after[0]) > 1):
            differences.append(f"Branch, fan-out or output tap changed at {source[0]}.{source[1]}: "
                               f"{before[0]} -> {after[0]} loads, {before[1]} -> {after[1]} external outputs")
    return differences


def comparison(status, differences, mapping=None, correspondence=None):
    return {"status": status, "differences": differences, "suggested_map": mapping or {},
            "correspondence": correspondence}


def compare(case, ir, physical_map=None):
    blocking = [c["detail"] for c in case.get("concerns", []) if c["blocking"]]
    if blocking:
        return comparison(MANUAL, blocking)
    expected = physical_case(case)
    try:
        actual = device_graph(ir)
    except (KeyError, TypeError, ValueError, AttributeError) as error:
        return comparison(MANUAL, [f"Unreadable or incomplete device IR: {error}"])
    if physical_map is not None:
        if (set(physical_map) != set(expected.roles) or set(physical_map.values()) != set(actual.roles)
                or len(set(physical_map.values())) != len(physical_map)
                or any(expected.roles[a][0] != actual.roles[b][0] for a, b in physical_map.items())):
            raise ValueError("A verified physical map must pair every reference and observed vertex once, gate to gate and port to port")
        differences = diagnostics(expected, actual, physical_map)
        return comparison(INCORRECT if differences else CORRECT, differences, physical_map, "verified physical map")
    maps, topology_only, bounded = matching_maps(expected, actual)
    if maps:
        candidate = maps[0]
        counts = Counter("gate" if k == "gate" else label for k, label in expected.roles.values())
        if max(counts.values(), default=0) <= 1:
            return comparison(CORRECT, [], candidate, "single physical vertex of each kind")
        reason = ("Several exact graph mappings fit the IR" if len(maps) > 1
                  else "The IR matches structurally under the suggested mapping")
        return comparison(MANUAL, [reason + ". Check the gate labels and port endpoints against the printed board and review overlay."],
                          candidate, "unverified structural mapping")
    if bounded:
        return comparison(MANUAL, ["Graph search limit reached. Supply a verified physical map."])
    guess = topology_only or vertex_guess(expected, actual)
    differences = diagnostics(expected, actual, guess)
    return comparison(INCORRECT, differences or ["No pin-preserving graph mapping matches the reference"],
                      guess, "diagnostic alignment; vertex labels may vary")


def report_fields(body):
    keys = {"capture_id", "timing_version", "result_attempt", "result_outcome", "entity_name"}
    fields = {}
    for line in body.splitlines():
        key, _, value = line.partition("=")
        if key in keys and value:
            fields[key] = value
    return fields


def review_hints(body):
    """Only the still/graph sections apply to a physical identity check."""
    still = body.split("== STILL", 1)[-1].split("== LIVE FRAME", 1)[0]
    return [line.strip() for line in still.splitlines()
            if "marker id " in line or "free end at (" in line or line.startswith("PROBLEM SHOWN")]


def compare_export(case, folder, physical_map=None):
    path = folder / "ir.json"
    report = folder / "report.txt"
    if not report.is_file() or not (folder / "still_raw.png").is_file():
        return comparison(MANUAL, ["Review report or still image is missing"])
    try:
        body = report.read_text(encoding="utf-8-sig")
    except (OSError, ValueError) as error:
        return comparison(MANUAL, [f"Could not read the still-detection report: {error}"])
    data, ir_error = None, None
    if path.is_file():
        try:
            data = read_json(path)
        except (OSError, ValueError) as error:
            ir_error = str(error)
    geometry = capture_geometry(case, data, folder, body)
    geometry_map = geometry["proposed_map"] if geometry["status"] == "matched" else None
    used = physical_map if physical_map is not None else geometry_map

    def assessed_graph():
        result = compare(case, data, used)
        if used is not None and result["correspondence"] == "verified physical map":
            result["correspondence"] = ("verified operator mapping" if physical_map is not None
                                        else "automatic physical mapping from still geometry")
        return result

    problem = next((line.split(": ", 1)[-1] for line in body.splitlines()
                    if line.startswith("PROBLEM SHOWN TO THE USER: ")), None)
    if not problem and "\nno detection\n" in body and "\nno graph\n" in body:
        problem = "Saved review reports no detection or graph"
    needs_mapping = False
    if problem:
        outcome = comparison(DETECTION_FAILURE, [problem])
        if data is not None:
            outcome["graph_diagnostics"] = assessed_graph()
    elif ir_error:
        outcome = comparison(MANUAL, [f"Could not read device IR: {ir_error}"])
    elif not path.is_file():
        outcome = comparison(MANUAL, ["No IR or explicit detection failure was saved"])
    else:
        outcome = assessed_graph()
        # A structural match, including a single port of each direction, cannot
        # prove that the endpoints occupy the correct physical locations.
        if used is None and (outcome["status"] == CORRECT or outcome["correspondence"] ==
                             "unverified structural mapping"):
            needs_mapping = True
            proposed = geometry["proposed_map"] if geometry["complete_proposal"] else {}
            outcome = comparison(MANUAL, geometry["reasons"] or ["Physical correspondence is unverified"],
                                 proposed, "unverified still geometry")
    outcome["physical_evidence"] = geometry
    outcome["requires_operator_mapping"] = needs_mapping
    return outcome


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("references", type=Path)
    parser.add_argument("case")
    parser.add_argument("ir", type=Path, help="IR JSON, or a full review export folder")
    parser.add_argument("--physical-map", type=Path, help="Reviewed JSON mapping of reference labels to IR IDs")
    args = parser.parse_args()
    try:
        case = read_json(args.references)["cases"][args.case.upper()]
        mapping = read_json(args.physical_map) if args.physical_map else None
        result = (compare_export(case, args.ir, mapping) if args.ir.is_dir()
                  else compare(case, read_json(args.ir), mapping))
    except (OSError, ValueError, KeyError, TypeError) as error:
        parser.error(str(error))
    print(json.dumps(result, indent=2))
    return {CORRECT: 0, INCORRECT: 1, MANUAL: 2, DETECTION_FAILURE: 1}[result["status"]]


if __name__ == "__main__":
    raise SystemExit(main())
