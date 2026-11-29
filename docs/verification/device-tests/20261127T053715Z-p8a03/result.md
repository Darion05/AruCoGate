# p8a03: PASS

- **PASS** no_markers: the photo is rejected with the expected message (Capture photo; Captured photo; Hide the text, show only the photo; No gate blocks were found in the photo.; Check that every block is inside the frame, evenly lit and in focus, then retake the photo.; Save debug files)
- **PASS** no_markers: a retake prompt is shown
- **OBSERVED** no_markers: an Approve button is on screen (no)
- **PASS** unapproved_marker: the photo is rejected with the expected message (Capture photo; Captured photo; Hide the text, show only the photo; Marker ID 7 is not an approved gate block.; Remove or replace the block(s) outlined in red, then retake the photo.; Save debug files)
- **PASS** unapproved_marker: a retake prompt is shown
- **OBSERVED** unapproved_marker: an Approve button is on screen (no)
- **PASS** no circuit file or VHDL was written by either photo
