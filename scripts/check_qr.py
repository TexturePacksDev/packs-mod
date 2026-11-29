"""Decodes the QR samples written by QrCodeTest (core/build/qr-check) with OpenCV and compares the text.

Usage: python -I scripts/check_qr.py [dir]   (needs opencv-python)
"""
import os
import sys

import cv2

folder = sys.argv[1] if len(sys.argv) > 1 else os.path.join("core", "build", "qr-check")
ok = bad = 0
detector = cv2.QRCodeDetector()
with open(os.path.join(folder, "index.tsv"), encoding="utf-8") as index:
    for line in index:
        name, expected = line.rstrip("\n").split("\t", 1)
        image = cv2.imread(os.path.join(folder, name))
        text, _, _ = detector.detectAndDecode(image)
        if text == expected:
            ok += 1
            print("OK  ", name)
        else:
            bad += 1
            print("FAIL", name, repr(text))
print(f"{ok} decoded, {bad} failed")
sys.exit(1 if bad else 0)
