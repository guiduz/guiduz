"""Prova l'APK release su un emulatore con root: batteria, chiamate simulate, SOS.

Uso: python3 e2e/prova.py app-release.apk   (serve un'immagine "default", non "google_apis_playstore")
"""
import json
import pathlib
import re
import subprocess
import sys
import time

PKG = "it.guiduz.seniorcare"
STORE = f"/data/data/{PKG}/files/datastore/seniorcare.preferences_pb"
OUT = pathlib.Path(__file__).parent / "esiti"
MARIA, SCONOSCIUTO = "3331234567", "3209998887"
errors = []


def adb(*args, timeout=60):
    done = subprocess.run(["adb", *args], capture_output=True, timeout=timeout)
    return (done.stdout + done.stderr).decode(errors="replace").strip()


def sh(command, **kw):
    return adb("shell", command, **kw)


def until(what, probe, seconds=30):
    end = time.time() + seconds
    while time.time() < end:
        if probe():
            return True
        time.sleep(0.5)
    return False


def check(name, ok, detail=""):
    print(("OK      " if ok else "ERRORE  ") + name + (f"  [{detail}]" if detail else ""), flush=True)
    if not ok:
        errors.append(name)


def shot(name):
    with open(OUT / f"{name}.png", "wb") as f:
        subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=f, timeout=60)


def varint(n):
    out = b""
    while n > 127:
        out += bytes([n & 127 | 128])
        n >>= 7
    return out + bytes([n])


def field(number, data):
    return varint(number << 3 | 2) + varint(len(data)) + data


def configure(**changes):
    """Scrive le impostazioni come le salverebbe la configurazione guidata (DataStore protobuf)."""
    settings = {
        "setupCompleted": True, "ownerName": "Rosa", "dayStartHour": 0, "dayEndHour": 24,
        "contacts": [{"id": "1", "name": "Maria", "phone": MARIA, "isCaregiver": True}], **changes,
    }
    entry = field(1, b"settings") + field(2, field(5, json.dumps(settings).encode()))
    (OUT / "store").write_bytes(field(1, entry))
    sh(f"am force-stop {PKG}")
    adb("push", str(OUT / "store"), "/data/local/tmp/store")
    sh(f"mkdir -p {STORE.rsplit('/', 1)[0]}; cp /data/local/tmp/store {STORE}; "
       f"chown -R $(stat -c %u:%g /data/data/{PKG}) /data/data/{PKG}/files; restorecon -R /data/data/{PKG}/files")
    sh(f"am start -W -n {PKG}/.MainActivity")
    up = until("servizio", lambda: "isForeground=true" in sh(f"dumpsys activity services {PKG}"))
    time.sleep(3)
    return up


def diary():
    return sh(f"cat {STORE}")


def ringer():
    dump = sh("dumpsys audio")
    mode = re.search(r"mode \(external\) = (\w+)", dump) or re.search(r"Ringer mode[^\n]*\n[^\n]*?(NORMAL|SILENT|VIBRATE)", dump)
    volume = re.search(r"- STREAM_RING:.*?streamVolume:(\d+)", dump, re.S)
    if not volume:
        volume = re.search(r"- STREAM_RING:.*?Current:[^\n]*?speaker\): (\d+)", dump, re.S)
    return (mode.group(1) if mode else "?", int(volume.group(1)) if volume else -1)


def call_state():
    states = re.findall(r"mCallState=(\d)", sh("dumpsys telephony.registry"))
    return max(states, default="0")


def incoming(number, seconds=8):
    """Fa squillare il telefono e restituisce (ha squillato, stati della suoneria osservati)."""
    adb("emu", "gsm", "call", number)
    seen, rang, end = [], False, time.time() + seconds
    while time.time() < end:
        rang = rang or call_state() == "1"
        seen.append(ringer())
        time.sleep(0.5)
    return rang, seen


def hang_up(number):
    adb("emu", "gsm", "cancel", number)
    until("linea libera", lambda: call_state() == "0")


def main(apk):
    OUT.mkdir(exist_ok=True)
    adb("root")
    adb("wait-for-device")
    print(adb("install", "-r", "-g", apk, timeout=180))
    sh(f"appops set {PKG} SYSTEM_ALERT_WINDOW allow; cmd notification allow_dnd {PKG}; "
       f"cmd role add-role-holder android.app.role.CALL_SCREENING {PKG}; dumpsys deviceidle whitelist +{PKG}")
    print("filtro chiamate:", sh("cmd role get-role-holders android.app.role.CALL_SCREENING"))
    sh("settings put system screen_off_timeout 1800000; input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
    check("rete mobile simulata", until("rete", lambda: "IN_SERVICE" in re.sub("OUT_OF_SERVICE", "", sh("dumpsys telephony.registry")), 90))

    check("il servizio parte", configure())
    shot("1_home")

    sh("dumpsys battery unplug; dumpsys battery set level 9")
    check("batteria al 9%: avviso a schermo", until("avviso", lambda: re.search(r"[Rr]esumed.*AlertActivity", sh("dumpsys activity activities"))))
    time.sleep(2)
    shot("2_batteria")
    check("batteria al 9%: SMS al familiare", until("SMS", lambda: "SMS inviato a Maria" in diary()))
    sh("dumpsys battery reset")
    check("in carica: l'avviso si chiude", until("chiuso", lambda: not re.search(r"[Rr]esumed.*AlertActivity", sh("dumpsys activity activities"))))
    sh("input keyevent KEYCODE_HOME")

    for mode in ("VIBRATE", "SILENT"):
        sh(f"cmd audio set-ringer-mode {mode}")
        time.sleep(1)
        if mode == "VIBRATE" and ringer()[0] != mode:  # il comando esiste solo da Android 15
            sh("cmd media_session volume --stream 2 --set 0; media volume --stream 2 --set 0")
        time.sleep(1)
        before = ringer()
        if before[0] != mode:
            print(f"--      non riesco a impostare {mode} su questa versione: {before}")
            continue
        rang, seen = incoming(MARIA)
        shot(f"3_chiamata_{mode.lower()}")
        check(f"{mode}: la chiamata di Maria squilla forte", rang and any(m == "NORMAL" and v >= 6 for m, v in seen), f"prima {before}, durante {sorted(set(seen))}")
        hang_up(MARIA)
        check(f"{mode}: dopo la chiamata torna discreto", until("ripristino", lambda: ringer()[0] != "NORMAL", 20), f"dopo {ringer()}")
        check(f"{mode}: il Non disturbare non resta acceso", mode == "SILENT" or sh("settings get global zen_mode") == "0", sh("settings get global zen_mode"))

        rang, seen = incoming(SCONOSCIUTO, 5)
        check(f"{mode}: per uno sconosciuto il volume non cambia", rang and all(m != "NORMAL" for m, _ in seen), f"{sorted(set(seen))}")
        hang_up(SCONOSCIUTO)
    sh("cmd notification set_dnd off; cmd audio set-ringer-mode NORMAL")

    # Numeri diversi a ogni giro: dopo due chiamate ravvicinate Android lascia passare chiunque.
    for dnd, number in (("priority", "3331110001"), ("alarms", "3331110002"), ("none", "3331110003")):
        configure(contacts=[{"id": "1", "name": "Maria", "phone": number, "isCaregiver": True}])
        sh("input keyevent KEYCODE_HOME")
        sh(f"cmd notification set_dnd {dnd}")
        time.sleep(2)
        zen = sh("settings get global zen_mode")
        rang, seen = incoming(number, 6)
        sounds = sorted({u for u in re.findall(r"state:started[^\n]*?usage=(USAGE_ALARM|USAGE_NOTIFICATION_RINGTONE)", sh("dumpsys audio"))})
        check(f"Non disturbare ({dnd}): il telefono suona", rang and bool(sounds), f"zen {zen}, suoni {sounds}, suoneria {sorted(set(seen))}")
        hang_up(number)
        check(f"Non disturbare ({dnd}): il suono si ferma", until("silenzio", lambda: not re.search(r"state:started[^\n]*?usage=(USAGE_ALARM|USAGE_NOTIFICATION_RINGTONE)", sh("dumpsys audio")), 10))
        time.sleep(2)
        after = sh("settings get global zen_mode")
        if dnd == "none":  # qui spegnerlo è l'unico modo per farsi sentire
            print(f"--      silenzio totale: zen prima {zen}, dopo {after}")
        else:
            check(f"Non disturbare ({dnd}): resta come lo ha messo l'utente", after == zen, f"{zen} -> {after}")
        sh("cmd notification set_dnd off")

    configure(unknownCallerPolicy="BLOCK")
    sh("input keyevent KEYCODE_HOME")
    adb("emu", "gsm", "call", SCONOSCIUTO)
    # Per un attimo la linea risulta comunque "in arrivo": conta che venga chiusa senza suonare.
    until("diario", lambda: "Chiamata rifiutata" in diary(), 10)
    time.sleep(2)
    playing = "usage=USAGE_NOTIFICATION_RINGTONE" in "".join(l for l in sh("dumpsys audio").splitlines() if "state:started" in l)
    check("rifiuta sconosciuti: non squilla", "Chiamata rifiutata" in diary() and call_state() == "0" and not playing)
    hang_up(SCONOSCIUTO)
    rang, _ = incoming(MARIA, 5)
    check("rifiuta sconosciuti: Maria passa", rang)
    hang_up(MARIA)

    sh(f"am start -W -n {PKG}/.MainActivity")
    time.sleep(3)
    sh("uiautomator dump /data/local/tmp/ui.xml")
    ui = sh("cat /data/local/tmp/ui.xml")
    box = re.search(r'(?:text|content-desc)="SOS[^"]*"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', ui)
    check("il tasto SOS è visibile", bool(box))
    if box:
        l, t, r, b = map(int, box.groups())
        x, y = (l + r) // 2, (t + b) // 2
        sh(f"input swipe {x} {y} {x} {y} 1500")
        time.sleep(2)
        check("SOS: 1,5 secondi non bastano", call_state() == "0")
        sh(f"input swipe {x} {y} {x + 8} {y + 8} 3600")
        check("SOS: parte la chiamata", until("chiamata", lambda: call_state() == "2", 20))
        time.sleep(3)
        shot("4_sos")
        check("SOS: vivavoce attivo", bool(re.search(r"Telecom.*(route: SPEAKER|ActiveSpeakerRoute)", adb("logcat", "-d", timeout=120))))
        check("SOS: SMS di aiuto", until("SMS", lambda: diary().count("SMS inviato a Maria") >= 1, 30))
        hang_up(MARIA)
        sh("input keyevent KEYCODE_ENDCALL")

    crash = sh("logcat -d -b crash")
    check("nessun crash", PKG not in crash, crash[:1500] if PKG in crash else "")
    text = diary()
    print("\nDiario:\n" + "\n".join(re.findall(r'"text":"([^"]*)"', text)))
    (OUT / "logcat.txt").write_text(adb("logcat", "-d", timeout=120))
    print(f"\n{len(errors)} errori" + (": " + "; ".join(errors) if errors else ""))
    sys.exit(bool(errors))


main(sys.argv[1])
