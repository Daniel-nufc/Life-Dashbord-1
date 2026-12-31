"""Rechnet das App-Symbol: eine Glaskugel vor zwei Farbflächen (pip install mitsuba numpy pillow; braucht LLVM).
Aufruf: python logo.py app/src/main/res   (etwa 6 Minuten auf vier Kernen)"""
import sys

import mitsuba as mi
import numpy as np
from PIL import Image

mi.set_variant("llvm_ad_rgb")
from mitsuba import ScalarTransform4f as T

WAND, TISCH, KIPPEN = "0d1f8c", "ff6a3d", -14
GROSS, RUNDEN = 1080, 16


def farbe(s):
    return {"type": "rgb", "value": [(int(s[i:i + 2], 16) / 255) ** 2.2 for i in (0, 2, 4)]}


def szene(brechung):
    k = np.radians(KIPPEN)
    return mi.load_dict({
        "type": "scene", "integrator": {"type": "path", "max_depth": 14},
        "kamera": {
            "type": "perspective", "fov": 25.6,
            "to_world": T().look_at(origin=[0, 1.02, 9], target=[0, 0, 0], up=[float(np.sin(k)), float(np.cos(k)), 0]),
            "film": {"type": "hdrfilm", "width": GROSS, "height": GROSS, "rfilter": {"type": "gaussian"}, "pixel_format": "rgb"},
            "sampler": {"type": "independent", "sample_count": 48},
        },
        "tisch": {
            "type": "rectangle", "to_world": T().translate([0, -1.001, 0]).rotate([1, 0, 0], -90).scale([60, 9, 1]),
            "stoff": {"type": "roughplastic", "diffuse_reflectance": farbe(TISCH), "alpha": 0.35, "int_ior": 1.35},
        },
        "wand": {"type": "rectangle", "to_world": T().translate([0, 28.999, -9]).scale([60, 30, 1]), "stoff": {"type": "diffuse", "reflectance": farbe(WAND)}},
        "kugel": {"type": "sphere", "radius": 1.0, "stoff": {"type": "dielectric", "int_ior": brechung, "ext_ior": 1.0}},
        "lampe": {
            "type": "rectangle", "to_world": T().look_at(origin=[-4.6, 7.5, 3.2], target=[0, -0.3, 0], up=[0, 1, 0]).scale([2, 2, 1]),
            "licht": {"type": "area", "radiance": {"type": "rgb", "value": [33, 32, 30.4]}},
        },
        "raum": {"type": "constant", "radiance": {"type": "rgb", "value": [0.17] * 3}},
    })


# Rot, Grün und Blau brechen verschieden stark: das gibt den feinen Farbsaum von echtem Glas.
# Die hellsten Durchgänge fallen je Punkt weg, sonst bleiben einzelne Funken stehen
kanaele = []
for c, brechung in enumerate((1.510, 1.520, 1.533)):
    s = szene(brechung)
    r = np.sort(np.stack([np.minimum(np.array(mi.render(s, seed=100 * c + i))[..., c], 3) for i in range(RUNDEN)]), 0)
    kanaele.append(r[1:-1].mean(0))
b = np.stack(kanaele, -1) * 1.4
b = np.where(b > 0.8, 0.8 + 0.2 * np.tanh((b - 0.8) / 0.2), b)
bild = Image.fromarray((np.clip(b, 0, 1) ** (1 / 2.2) * 255).astype(np.uint8))
bild.save(sys.argv[1] + "/drawable-nodpi/logo_gross.webp", quality=90, method=6)
bild.resize((432, 432), Image.LANCZOS).save(sys.argv[1] + "/mipmap-xxxhdpi/ic_launcher_foreground.webp", quality=94, method=6)
