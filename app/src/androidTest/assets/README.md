# Test assets (androidTest only; not packaged in the app APK)

`p8a_and_not.png` (1600 x 1200, 8-bit grey, 13.8 KB): a synthetic reference scene, an AND gate whose output is wired to a NOT gate, both
AND inputs and the NOT output on free-ended wires. Reference circuit: `AND`, `NOT`; `in_a` -> `node_1.A`, `in_b` -> `node_1.B`,
`node_1.Z` -> `node_2.A`, `node_2.Z` -> `out_z`. It is synthetic: it says nothing about real-photo accuracy.

Made with the project's own generator, deterministic and with sensor noise switched off (so the file is small):

```python
# from tools/recognition-eval/
import numpy as np, generate_synthetic as g
rng = np.random.default_rng(1)
a, n = g.Gate("AND", 500, 600), g.Gate("NOT", 1050, 600)
g.scene("out", "p8a_and_not", "reference", [a, n],
        [g.in_wire(a, 0, "A"), g.in_wire(a, 0, "B"), g.link(a, 0, n, 1, "A"), g.out_wire(n, 1)], rng, noise=0.0, blur=0.8)
```

It was run through the desktop recognition evaluator (`tools/recognition-eval`) before it was committed: graph exact match and
pixels -> IR JSON passed (1 of 1), with P8B absent.
