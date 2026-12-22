#!/usr/bin/env python3
"""Reads the current home screen over adb, whatever launcher draws it, into layout.txt. Changes nothing on the phone.

Unlock the phone, press Home, then run:  python3 read_layout.py
It presses Home, swipes through the pages and notes the name and place of everything on them.
"""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET


def adb(*args):
    done = subprocess.run(["adb", *args], capture_output=True, text=True, encoding="utf-8")
    if done.returncode:
        sys.exit("adb: " + (done.stderr or done.stdout).strip())
    return done.stdout


def items(xml):
    """(name, x, y, width, height) of everything with a name, in reading order."""
    found = []
    for node in ET.fromstring(xml).iter("node"):
        name = (node.get("content-desc") or node.get("text") or "").strip().replace("\n", " ")
        x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", node.get("bounds")))
        if name and x2 > x1 and y2 > y1:
            found.append((name, x1, y1, x2 - x1, y2 - y1))
    return sorted(set(found), key=lambda i: (i[2], i[1]))


def screen():
    text = adb("exec-out", "uiautomator", "dump", "/dev/tty")
    if "</hierarchy>" not in text:
        sys.exit("The phone did not answer. Unlock it, press Home and try again.")
    return items(text[text.index("<?xml"):text.index("</hierarchy>") + len("</hierarchy>")])


def main():
    width, height = map(int, re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1])
    adb("shell", "input", "keyevent", "HOME")
    time.sleep(1.5)
    pages = []
    for _ in range(15):
        page = screen()
        if page in pages:
            break
        pages.append(page)
        adb("shell", "input", "swipe", str(width * 8 // 10), str(height // 2), str(width * 2 // 10), str(height // 2), "200")
        time.sleep(1.5)
    adb("shell", "input", "keyevent", "HOME")
    with open("layout.txt", "w", encoding="utf-8") as out:
        out.write(f"screen {width}x{height}\n")
        for number, page in enumerate(pages, 1):
            out.write(f"\npage {number}\n" + "".join(f"{x},{y} {w}x{h} {name}\n" for name, x, y, w, h in page))
    print(f"Wrote layout.txt, {len(pages)} pages.")


if __name__ == "__main__":
    main()
