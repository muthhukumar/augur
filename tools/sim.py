#!/usr/bin/env python3
"""Runs Augur's home in the simulator with a phone's worth of apps, and real history if you have an export.

    python3 tools/sim.py [--db augur.db] [--apk app-debug.apk] [--samples] [--at 23] [--alarm 06:45] [--wallpaper picture] [--faces folder] [--reset | --first-run] [-- apksim options]

The simulator (apksim) has no other apps, so home has nothing to suggest. This builds a tiny stub app for each
entry in APPS (same package name and label, an activity that says its name) and puts them on the device next to
Augur, which draws them with their real icons (sim_icons.py). `--samples` puts sample notifications, music, an install,
tasks, reading and people to call on home; `--faces` has their pictures (0.jpg, 1.jpg, ...). `--wallpaper` is a picture behind
home: the simulator has none, and glass can't be judged on black (add `-- --appearance dark` for a dark one). `--db` is an exported database (Settings → Data): it becomes the debug build's
database. `--at` is the hour it is there (0 to 23), by another time zone; the history keeps its times of day, so home does what
it would do at that hour. `--alarm` sets the sample alarm. `--reset` forgets the simulator's Augur data first; `--first-run` does too,
and starts in onboarding. Drive it with `EMU_OUT=/tmp/emu-augur emu …`.
"""
import argparse, colorsys, hashlib, os, shutil, sqlite3, subprocess, sys, time, zipfile
from datetime import datetime, timezone
from pathlib import Path

import sim_icons

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "build/sim"
SDK = Path(os.environ.get("ANDROID_HOME", Path.home() / "Library/Android/sdk"))
DATA = Path.home() / "Library/Application Support/apksim/cache/data/com.muthukumar.augur/default"
EMU = Path.home() / "workspace/kit/scripts/emu"

APPS = {
    "com.twitter.android": "X", "com.anthropic.claude": "Claude", "com.muthukumar.northstar": "Northstar",
    "ai.opencode.mobilecode": "OpenCode", "com.muthukumar.parcel": "Parcel", "org.mozilla.firefox": "Firefox",
    "com.phonepe.app": "PhonePe", "com.google.android.youtube": "YouTube", "com.muthukumar.seal": "Seal",
    "com.sec.android.app.myfiles": "My Files", "com.samsung.android.dialer": "Phone", "com.muthukumar.atlas": "Atlas",
    "com.whatsapp": "WhatsApp", "com.idfcfirstbank.optimus": "IDFC FIRST Bank", "com.sec.android.app.clockpackage": "Clock",
    "com.openai.chatgpt": "ChatGPT", "com.microsoft.teams": "Teams", "com.google.android.apps.youtube.music": "YouTube Music",
    "com.sec.android.app.camera": "Camera", "com.android.vending": "Play Store", "ch.protonvpn.android": "Proton VPN",
    "com.google.android.keep": "Google Keep", "com.google.android.apps.maps": "Maps", "com.sec.android.gallery3d": "Gallery",
    "app.tide.finance": "Tide", "com.google.android.gm": "Gmail", "com.reddit.frontpage": "Reddit", "in.indwealth": "INDmoney",
}

# What a music app offers to cars and assistants; Augur knows it by that.
PLAYER = """
    <service android:name="stub.Music" android:exported="true"><intent-filter><action android:name="android.media.browse.MediaBrowserService"/></intent-filter></service>"""

MANIFEST = """<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{pkg}" android:versionCode="1" android:versionName="1">
  <uses-sdk android:minSdkVersion="30" android:targetSdkVersion="36"/>
  <application android:label="{label}" android:icon="@mipmap/ic" android:theme="@android:style/Theme.DeviceDefault.DayNight" android:hasCode="true">
    <activity android:name="stub.Main" android:exported="true"><intent-filter>
      <action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/>
    </intent-filter></activity>{more}
  </application></manifest>"""

ICON = """<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
  <background android:drawable="@color/bg"/><foreground android:drawable="@drawable/fg"/></adaptive-icon>"""

# A mark per app, drawn from its name: enough to tell the icons apart at a glance.
MARKS = [
    "M54,30 a24,24 0 1,0 0.1,0z", "M32,32 h44 v44 h-44z", "M54,28 L80,78 L28,78z", "M54,28 L80,54 L54,80 L28,54z",
    "M32,48 h44 v12 h-44z M48,32 h12 v44 h-12z", "M30,34 h48 v10 h-48z M30,50 h48 v10 h-48z M30,66 h30 v10 h-30z",
    "M54,30 a24,24 0 1,0 0.1,0z M54,42 a12,12 0 1,1 -0.1,0z",
]

JAVA = """package stub; public class Main extends android.app.Activity { protected void onCreate(android.os.Bundle b) { super.onCreate(b);
  android.widget.TextView t = new android.widget.TextView(this); t.setText(getApplicationInfo().loadLabel(getPackageManager())); t.setTextSize(32); t.setPadding(80, 240, 80, 80); setContentView(t); } }"""


def run(*cmd):
    subprocess.run([str(c) for c in cmd], check=True, stdout=subprocess.DEVNULL)


def newest(folder):
    return sorted((SDK / folder).iterdir(), key=lambda p: [int(n) for n in "".join(c if c.isdigit() else " " for c in p.name).split()])[-1]


def stub_apk(pkg, label, dex, jar, tools):
    apk = OUT / f"{pkg}.apk"
    if apk.exists():
        return apk
    n = int(hashlib.md5(pkg.encode()).hexdigest(), 16)
    r, g, b = colorsys.hls_to_rgb((n % 360) / 360, 0.42, 0.55)
    work = OUT / "work" / pkg
    shutil.rmtree(work, ignore_errors=True)
    for d in ("values", "drawable", "mipmap-anydpi-v26"):
        (work / "res" / d).mkdir(parents=True)
    (work / "AndroidManifest.xml").write_text(MANIFEST.format(pkg=pkg, label=label, more=PLAYER if "music" in pkg else ""))
    (work / "res/values/c.xml").write_text('<resources><color name="bg">#%02x%02x%02x</color></resources>' % (int(r * 255), int(g * 255), int(b * 255)))
    (work / "res/mipmap-anydpi-v26/ic.xml").write_text(ICON)
    (work / "res/drawable/fg.xml").write_text(
        '<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp" android:viewportWidth="108" '
        f'android:viewportHeight="108"><path android:fillColor="#fff" android:fillType="evenOdd" android:pathData="{MARKS[(n >> 16) % len(MARKS)]}"/></vector>')
    run(tools / "aapt2", "compile", "--dir", work / "res", "-o", work / "res.zip")
    run(tools / "aapt2", "link", "-I", jar, "--manifest", work / "AndroidManifest.xml", "-o", work / "u.apk", work / "res.zip")
    with zipfile.ZipFile(work / "u.apk", "a") as z:
        z.write(dex, "classes.dex")
    run(tools / "zipalign", "-f", "4", work / "u.apk", work / "a.apk")
    run(tools / "apksigner", "sign", "--ks", Path.home() / ".android/debug.keystore", "--ks-pass", "pass:android", "--out", apk, work / "a.apk")
    shutil.rmtree(work)
    return apk


def stubs():
    tools, jar = newest("build-tools"), newest("platforms") / "android.jar"
    dex = OUT / "classes.dex"
    if not dex.exists():
        src = OUT / "src/stub"
        src.mkdir(parents=True, exist_ok=True)
        (src / "Main.java").write_text(JAVA)
        run("javac", "--release", "17", "-cp", jar, "-d", OUT / "src", src / "Main.java")
        run(tools / "d8", "--min-api", "30", "--lib", jar, "--output", OUT, OUT / "src/stub/Main.class")
    return [stub_apk(p, l, dex, jar, tools) for p, l in APPS.items()]


def free_data():
    """The simulator's process can outlive `emu stop`; a second one then starts on empty data, in onboarding."""
    open_files = list((DATA / "databases").glob("*.db*"))
    for wait in range(40):
        held = subprocess.run(["lsof", "-t", *open_files], capture_output=True, text=True).stdout.split() if open_files else []
        if not held:
            return
        if wait == 10:
            subprocess.run(["kill", *held])
        time.sleep(0.25)
    sys.exit(f"The simulator (pid {' '.join(held)}) still has Augur's data open.")


def moved(db, hours):
    """Moves every time in the log by [hours], so that it is the same time of day in the simulator's zone as it was here."""
    with sqlite3.connect(db) as log:
        for (table,) in log.execute("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite%' AND name NOT LIKE 'room%'").fetchall():
            for _, column, *_ in log.execute(f'PRAGMA table_info("{table}")').fetchall():
                if column == "ts" or column.endswith("Ts"):
                    log.execute(f'UPDATE OR IGNORE "{table}" SET "{column}" = "{column}" + ? WHERE "{column}" > 1000000000000', (int(hours * 3_600_000),))


def zone_at(hour):
    """The whole-hour time zone where it is [hour] now, and how far it is behind this one, in hours."""
    now = datetime.now().astimezone()
    utc = datetime.now(timezone.utc).hour
    offset = (hour - utc + 11) % 24 - 11  # -11 to 12
    return f"Etc/GMT{-offset:+d}" if offset else "Etc/UTC", now.utcoffset().total_seconds() / 3600 - offset


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--db", type=Path)
    ap.add_argument("--apk", type=Path, default=ROOT / "app/build/outputs/apk/debug/app-debug.apk")
    ap.add_argument("--samples", action="store_true")
    ap.add_argument("--wallpaper", type=Path)
    ap.add_argument("--faces", type=Path)
    ap.add_argument("--at", type=int, choices=range(24), metavar="HOUR")
    ap.add_argument("--alarm", metavar="HH:MM")
    ap.add_argument("--reset", action="store_true")
    ap.add_argument("--first-run", action="store_true")
    ap.add_argument("options", nargs="*", help="more apksim options, after --")
    a = ap.parse_args()
    os.environ["EMU_OUT"] = "/tmp/emu-augur"
    zone, behind = zone_at(a.at) if a.at is not None else (None, 0)
    apks = stubs()
    subprocess.run([EMU, "stop"], stdout=subprocess.DEVNULL)
    free_data()
    if a.reset or a.first_run:
        shutil.rmtree(DATA, ignore_errors=True)
    db = DATA / "databases"
    db.mkdir(parents=True, exist_ok=True)
    if a.db:
        for f in db.glob("sim.db*"):
            f.unlink()
        shutil.copy(a.db, db / "sim.db")
        if behind:
            moved(db / "sim.db", behind)
    # The simulator's keystore doesn't outlive a run: a database keyed in the last one can't be opened again.
    if not (db / "sim.db").exists():
        for f in [*db.glob("augur.db*"), *(DATA / "no_backup").glob("augur.db*")]:
            f.unlink()
    store = DATA / "files/datastore/augur_settings.pb"
    store.parent.mkdir(parents=True, exist_ok=True)
    if not store.exists() and not a.first_run:
        # Straight to home (onboarded), and no repair of the log: the simulator doesn't list the stub apps as
        # launchable, so the repair would take most of the history for screens that aren't apps.
        store.write_bytes(bytes([0x28, 1, 0x68, 1]))  # onboarded = true, launch_repair_version = 1
    # Augur can't read another app's icon there: its debug build looks for these files.
    sim_icons.fetch(APPS, OUT / "icons")
    shutil.copytree(OUT / "icons", DATA / "files/sim-icons", dirs_exist_ok=True)
    samples = DATA / "files/sim-samples"
    samples.touch() if a.samples else samples.unlink(missing_ok=True)
    alarm = DATA / "files/sim-alarm"
    alarm.write_text(a.alarm) if a.alarm else alarm.unlink(missing_ok=True)
    wallpaper = DATA / "files/sim-wallpaper"
    shutil.copy(a.wallpaper, wallpaper) if a.wallpaper else wallpaper.unlink(missing_ok=True)
    shutil.rmtree(DATA / "files/sim-faces", ignore_errors=True)
    if a.faces:
        shutil.copytree(a.faces, DATA / "files/sim-faces")
    os.environ["EMU_APKSIM_ARGS"] = " ".join(["--activity com.muthukumar.augur/.HomeActivity", *(f"--peer {p}" for p in apks), *(["--timezone", zone] if zone else []), *a.options])
    sys.exit(subprocess.run([EMU, "launch", a.apk]).returncode)


main()
