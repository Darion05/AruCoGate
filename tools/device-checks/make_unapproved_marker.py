"""Write a printable ArUco marker the app must reject (TC-P8A-03 b).

The app approves marker IDs 0-5 only (AND, OR, NOT, NAND, NOR, XOR; GateLibrary.kt) in the 4x4_50 dictionary.
This writes ID 7 from the same dictionary, with a white quiet zone. Print it so the black square is about 3 cm wide,
as large as the gate markers on the layout sheets.

    python make_unapproved_marker.py [output.png] [id]
"""
import sys

import cv2
import numpy as np

path = sys.argv[1] if len(sys.argv) > 1 else "unapproved_marker_id7.png"
marker_id = int(sys.argv[2]) if len(sys.argv) > 2 else 7
if marker_id in range(6):
    sys.exit("IDs 0-5 are approved gate blocks. Pick another ID.")
dictionary = cv2.aruco.getPredefinedDictionary(cv2.aruco.DICT_4X4_50)
marker = cv2.aruco.generateImageMarker(dictionary, marker_id, 600)
page = np.full((900, 900), 255, np.uint8)
page[150:750, 150:750] = marker
cv2.imwrite(path, page)
found = cv2.aruco.ArucoDetector(dictionary).detectMarkers(page)[1]
print(f"Wrote {path}; detector reads ID {found.ravel().tolist()} (expected [{marker_id}]).")
