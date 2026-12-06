"""Exercise the signed downloadable APK via the launcher, on an Android 16 emulator with networking disabled."""
import re
import subprocess
import time
import xml.etree.ElementTree as ET

APK = "releases/VyletniKviz-2.7.8.apk"
PACKAGE = "cz.ctuprotebe.vyletnikviz.quality275"
ACTIVITY = PACKAGE + "/cz.ctuprotebe.vyletnikviz.MainActivity27"

def adb(*args):
    return subprocess.check_output(["adb", *args], text=True, timeout=45).strip()

def tree():
    adb("shell", "uiautomator", "dump", "/sdcard/quiz-test.xml")
    root=ET.fromstring(adb("exec-out", "cat", "/sdcard/quiz-test.xml"))
    # A cold CI emulator can show a system launcher ANR over the test app.
    labels=[n.get("text","") for n in root.iter("node")]
    if any("Quickstep" in v and "responding" in v for v in labels):
        close=next((n for n in root.iter("node") if n.get("text")=="Close app"),None)
        if close is not None:
            x1,y1,x2,y2=map(int,re.findall(r"\d+",close.get("bounds")))
            adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
            launch()
            adb("shell", "uiautomator", "dump", "/sdcard/quiz-test.xml")
            root=ET.fromstring(adb("exec-out", "cat", "/sdcard/quiz-test.xml"))
    return root

def find(needle, exact=False, view=None):
    needle = needle.casefold()
    for node in (tree() if view is None else view).iter("node"):
        label = node.get("text", "").strip().casefold()
        if (label == needle if exact else needle in label) and node.get("bounds"):
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
            if x2 > x1 and y2 > y1:
                return ((x1 + x2)//2, (y1 + y2)//2)
    return None

def tap(needle, *, scroll=None, exact=False, attempts=12):
    for unused in range(attempts):
        center = find(needle, exact)
        if center:
            return adb("shell", "input", "tap", *map(str, center))
        if scroll:
            width, height = map(int, re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1])
            y1,y2 = (0.80,0.35) if scroll=="down" else (0.32,0.80)
            adb("shell", "input", "swipe", str(width//2), str(int(height*y1)), str(width//2), str(int(height*y2)), "420")
        else:
            time.sleep(.25)
    print(adb("logcat","-b","crash","-d","-t","80"),flush=True)
    raise AssertionError(needle + ": " + ", ".join(e.get("text","") for e in tree().iter("node") if e.get("text")))

def launch():
    adb("shell", "am", "start", "-W", "-n", ACTIVITY)

# Use a deliberately invalid local test value. The test never sends it to OpenAI.
adb("shell","wm","dismiss-keyguard")
adb("shell", "svc", "wifi", "disable")
adb("shell", "svc", "data", "disable")
assert "Success" in adb("install", "-r", APK)
launch()
tap("Připojení k AI",scroll="down")
assert find("Zatím není uložený klíč")
tap("Vložte celý stávající klíč")
adb("shell", "input", "text", "sk-device-test-placeholder")
adb("shell", "input", "keyevent", "4")
tap("Uložit připojení",scroll="down")
assert find("Klíč je uložený v telefonu")
tap("Hlavní nabídka",scroll="down")
tap("Rychlá hra ve dvou",scroll="down")
for unused in range(10):
    view=tree()
    if find("Pokračovat v přípravě kvízu",view=view):
        break
    target=find("Hlavní nabídka",view=view) if find("Příprava čeká",view=view) else find("Uložit a pokračovat později",view=view)
    if target: adb("shell","input","tap",*map(str,target))
else:
    raise AssertionError("The online game did not pause")
assert find("Pokračovat v přípravě kvízu")
adb("shell","am","force-stop",PACKAGE)
assert "Success" in adb("install","-r",APK)
launch()
assert find("Pokračovat v přípravě kvízu")
tap("Připojení k AI",scroll="down")
assert find("Klíč je uložený v telefonu")
assert find("Ověřit uložený klíč")
print("Android 16: signed APK starts, stores the key, persists a paused online trip and retains its settings across an in-place install.",flush=True)
