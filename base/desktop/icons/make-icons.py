#!/usr/bin/env python3
# Myspoti, GPL-3.0.
# Package the shared Myspoti mark for the desktop launcher and window.
from pathlib import Path
from shutil import copyfile

icons = Path(__file__).resolve().parent
brand = icons.parents[2] / "docs" / "brand"
png = brand / "myspoti-logo-512.png"

copyfile(brand / "myspoti-logo.svg", icons / "myspoti.svg")
copyfile(png, icons / "myspoti.png")
copyfile(png, icons.parent / "src" / "main" / "resources" / "myspoti.png")
