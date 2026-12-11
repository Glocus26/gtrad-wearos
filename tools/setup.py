#!/usr/bin/env python3
"""Mise en route de Traduction pour Wear OS, en une commande :

    python tools/setup.py

1. demande la clé API Google Cloud (voir README) et la vérifie auprès de Google : traduction,
   et, si tu les as activées, reconnaissance et synthèse vocales ;
2. compile l'APK signé, clé intégrée ;
3. l'installe sur la montre, en t'aidant à la connecter en adb sans fil si besoin.

Aucune dépendance : uniquement la bibliothèque standard de Python 3.9+.
Options : --reset (ressaisir la clé), --no-key (APK sans clé : elle se saisit sur la montre),
--check (vérifier la clé, rien d'autre), --no-build, --no-install.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PROPS = ROOT / "apikey.properties"
PACKAGE = "com.ddc.wear.translate"
APK = ROOT / "app" / "build" / "outputs" / "apk" / "release" / "app-release.apk"
OUT_APK = ROOT / "release" / "Traduction-WearOS.apk"
KEY_SHAPE = re.compile(r"^AIza[0-9A-Za-z_-]{35}$")

TRANSLATION = "Cloud Translation API"
SPEECH = "Cloud Speech-to-Text API"
VOICE = "Cloud Text-to-Speech API"


def say(text: str = "") -> None:
    print(text, flush=True)


def title(text: str) -> None:
    say()
    say(f"== {text} ==")


def ask(prompt: str, default: str = "") -> str:
    suffix = f" [{default}]" if default else ""
    try:
        answer = input(f"{prompt}{suffix} : ").strip()
    except EOFError:
        # Pas de clavier (script lancé par un outil) : la valeur par défaut, ou on s'arrête.
        if default:
            return default
        say()
        say("Entrée attendue : relance ce script dans un terminal interactif.")
        raise SystemExit(2)
    return answer or default


def yes(prompt: str, default: bool = True) -> bool:
    try:
        answer = input(f"{prompt} ({'O/n' if default else 'o/N'}) : ").strip().lower()
    except EOFError:
        return default
    if not answer:
        return default
    return answer[0] in "oy"


# ───────────────────────────── apikey.properties ─────────────────────────────

def read_key() -> str:
    if PROPS.exists():
        for line in PROPS.read_text(encoding="utf-8").splitlines():
            line = line.strip()
            if line.startswith("apiKey="):
                return line.split("=", 1)[1].strip()
    return ""


def write_key(key: str) -> None:
    PROPS.write_text(
        "# Clé API Google Cloud intégrée à l'APK (ne pas partager, ne pas versionner).\n"
        f"apiKey={key}\n",
        encoding="utf-8",
    )


def masked(key: str) -> str:
    return f"{key[:6]}…{key[-4:]}" if len(key) > 12 else "…"


# ───────────────────────────── Signature (pour restreindre la clé) ─────────────────────────────

def certificate_sha1() -> str | None:
    """Empreinte SHA-1 du certificat qui signe l'APK, telle que la console Google Cloud la demande."""
    props: dict[str, str] = {}
    file = ROOT / "keystores" / "keystore.properties"
    if not file.exists():
        return None
    for line in file.read_text(encoding="utf-8").splitlines():
        if "=" in line and not line.strip().startswith("#"):
            name, value = line.split("=", 1)
            props[name.strip()] = value.strip()
    store = ROOT / "keystores" / Path(props.get("storeFile", "")).name
    keytool = shutil.which("keytool")
    if not keytool and os.environ.get("JAVA_HOME"):
        candidate = Path(os.environ["JAVA_HOME"]) / "bin" / ("keytool.exe" if os.name == "nt" else "keytool")
        keytool = str(candidate) if candidate.exists() else None
    if not keytool or not store.exists():
        return None
    # Le mot de passe passe par l'environnement, pas par la ligne de commande.
    env = dict(os.environ, TRANSLATE_STORE_PASS=props.get("storePassword", ""))
    result = subprocess.run(
        [keytool, "-list", "-v", "-keystore", str(store), "-alias", props.get("keyAlias", ""),
         "-storepass:env", "TRANSLATE_STORE_PASS"],
        capture_output=True, text=True, errors="replace", env=env,
    )
    # keytool écrit dans la langue et l'encodage de la console : seule la ligne
    # « SHA1: » (« SHA 1: » avec un Java en français) compte.
    match = re.search(r"SHA[- ]?1\s*:\s*([0-9A-F:]{59})", result.stdout or "", re.IGNORECASE)
    return match.group(1).upper() if match else None


# ───────────────────────────── Vérification de la clé ─────────────────────────────

def call(url: str, key: str, sha1: str | None, body: dict | None = None) -> tuple[int, dict]:
    """Appelle Google comme le fait l'app : clé en en-tête, avec l'identité de l'app Android."""
    headers = {"X-Goog-Api-Key": key}
    if sha1:
        headers["X-Android-Package"] = PACKAGE
        headers["X-Android-Cert"] = sha1.replace(":", "")
    data = None
    if body is not None:
        data = json.dumps(body).encode("utf-8")
        headers["Content-Type"] = "application/json; charset=utf-8"
    request = urllib.request.Request(url, data=data, headers=headers)
    try:
        with urllib.request.urlopen(request, timeout=20) as response:
            return response.status, json.loads(response.read().decode("utf-8") or "{}")
    except urllib.error.HTTPError as error:
        try:
            return error.code, json.loads(error.read().decode("utf-8") or "{}")
        except ValueError:
            return error.code, {}
    except (urllib.error.URLError, OSError) as error:
        return 0, {"error": {"message": str(error)}}


def diagnose(status: int, answer: dict, api: str) -> str:
    """Le problème, dit simplement, avec ce qu'il faut faire dans la console."""
    error = answer.get("error") or {}
    message = str(error.get("message", ""))
    reasons = {
        str(item.get("reason", "")).upper()
        for name in ("details", "errors")
        for item in (error.get(name) or [])
        if isinstance(item, dict)
    }
    text = message.lower()
    if status == 0:
        return f"pas de connexion à Google ({message})"
    if "API_KEY_INVALID" in reasons or "api key not valid" in text:
        return "Google ne reconnaît pas cette clé (erreur de copie ?)"
    if "SERVICE_DISABLED" in reasons or "ACCESSNOTCONFIGURED" in reasons or "has not been used in project" in text or "it is disabled" in text:
        return f"« {api} » n'est pas activée dans ton projet (API et services > Bibliothèque)"
    if "BILLING_DISABLED" in reasons or "billing" in text:
        return "le projet n'a pas de compte de facturation (Facturation > Associer un compte)"
    if any(reason.startswith("API_KEY_") and reason.endswith("_BLOCKED") for reason in reasons) or "are blocked" in text:
        return f"les restrictions de la clé bloquent « {api} » (Identifiants > la clé > Restrictions)"
    if status == 429 or error.get("status") == "RESOURCE_EXHAUSTED":
        return "quota épuisé pour le moment"
    return f"réponse inattendue {status} : {message or 'sans détail'}"


def check_key(key: str, sha1: str | None) -> bool:
    """Vérifie les trois API. Renvoie False quand la traduction elle-même ne marche pas."""
    status, answer = call("https://translation.googleapis.com/language/translate/v2/languages?target=fr", key, sha1)
    if status == 200:
        count = len(((answer.get("data") or {}).get("languages")) or [])
        say(f"  ✓ Traduction : OK ({count} langues)")
    else:
        say(f"  ✗ Traduction : {diagnose(status, answer, TRANSLATION)}")
        return False

    # Une vraie traduction : c'est elle qui exige le compte de facturation.
    status, answer = call(
        "https://translation.googleapis.com/language/translate/v2", key, sha1,
        {"q": ["Bonjour"], "source": "fr", "target": "en", "format": "text"},
    )
    if status == 200:
        translated = (((answer.get("data") or {}).get("translations")) or [{}])[0].get("translatedText", "?")
        say(f"  ✓ Essai : « Bonjour » → « {translated} »")
    else:
        say(f"  ✗ Essai de traduction : {diagnose(status, answer, TRANSLATION)}")
        return False

    # Facultatives : elles servent de secours quand la montre n'a pas la langue.
    status, answer = call(
        "https://speech.googleapis.com/v1/speech:recognize", key, sha1,
        {"config": {"encoding": "LINEAR16", "sampleRateHertz": 16000, "languageCode": "fr-FR"}, "audio": {"content": ""}},
    )
    # Sans audio, Google répond « requête invalide » : la clé et l'API sont donc acceptées.
    reasons = diagnose(status, answer, SPEECH)
    if status == 200 or (status == 400 and reasons.startswith("réponse inattendue")):
        say("  ✓ Dictée par Google Cloud (facultatif) : OK")
    else:
        say(f"  – Dictée par Google Cloud (facultatif) : {reasons}")

    status, answer = call("https://texttospeech.googleapis.com/v1/voices?languageCode=fr-FR", key, sha1)
    if status == 200:
        say("  ✓ Voix Google Cloud (facultatif) : OK")
    else:
        say(f"  – Voix Google Cloud (facultatif) : {diagnose(status, answer, VOICE)}")
    return True


def configure_key(reset: bool, sha1: str | None) -> str:
    title("1/3  Clé API Google Cloud")
    key = "" if reset else read_key()
    if key:
        say(f"Clé enregistrée : {masked(key)}  (--reset pour en changer)")
    else:
        say("Colle la clé créée dans Google Cloud (README > Mise en route). Elle commence par « AIza ».")
        say("Laisse vide pour un APK sans clé : elle se saisira alors sur la montre.")
    while True:
        if not key:
            key = "".join(ask("Clé API", default="-").split())
            if key == "-":
                say("  Pas de clé intégrée.")
                return ""
        if not KEY_SHAPE.match(key):
            say("  Cela ne ressemble pas à une clé Google (AIza… et 39 caractères en tout).")
            key = ""
            continue
        say("Vérification auprès de Google…")
        if check_key(key, sha1):
            write_key(key)
            say(f"  Clé enregistrée dans {PROPS.name} (ce fichier reste sur ce PC).")
            return key
        if yes("  Garder cette clé quand même ?", default=False):
            write_key(key)
            return key
        key = ""


# ───────────────────────────── Compilation et installation ─────────────────────────────

def build() -> bool:
    title("2/3  Compilation")
    wrapper = ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
    command = [str(wrapper), ":app:assembleRelease", "--console=plain", "-q"]
    say("Compilation de l'APK (quelques minutes la première fois)…")
    result = subprocess.run(command, cwd=ROOT, shell=(os.name == "nt"))
    if result.returncode != 0 or not APK.exists():
        say("  La compilation a échoué (voir les messages ci-dessus).")
        return False
    OUT_APK.parent.mkdir(exist_ok=True)
    shutil.copyfile(APK, OUT_APK)
    say(f"  APK prêt : {OUT_APK}  ({OUT_APK.stat().st_size // 1024} Ko)")
    return True


def find_adb() -> str | None:
    found = shutil.which("adb")
    if found:
        return found
    candidates = []
    local = ROOT / "local.properties"
    if local.exists():
        for line in local.read_text(encoding="utf-8").splitlines():
            if line.startswith("sdk.dir="):
                sdk = line.split("=", 1)[1].replace("\\:", ":").replace("\\\\", "\\")
                candidates.append(Path(sdk))
    for variable in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        if os.environ.get(variable):
            candidates.append(Path(os.environ[variable]))
    if os.environ.get("LOCALAPPDATA"):
        candidates.append(Path(os.environ["LOCALAPPDATA"]) / "Android" / "Sdk")
    for sdk in candidates:
        adb = sdk / "platform-tools" / ("adb.exe" if os.name == "nt" else "adb")
        if adb.exists():
            return str(adb)
    return None


def devices(adb: str) -> list[str]:
    output = subprocess.run([adb, "devices"], capture_output=True, text=True, errors="replace").stdout
    return [line.split()[0] for line in output.splitlines()[1:] if line.strip().endswith("device")]


def connect_watch(adb: str) -> None:
    """Guide l'association en adb sans fil (aucun câble sur une Pixel Watch)."""
    say("Sur la montre : Paramètres > Options pour les développeurs > Débogage sans fil")
    say("(montre et PC sur le même Wi-Fi), puis « Associer un nouvel appareil ».")
    pairing = ask("Adresse d'association affichée (IP:port), vide si déjà associée", default="-")
    if pairing != "-":
        code = ask("Code d'association à 6 chiffres")
        result = subprocess.run([adb, "pair", pairing, code], capture_output=True, text=True, errors="replace")
        say("  " + (result.stdout.strip() or result.stderr.strip()))
    address = ask("Adresse de l'écran « Débogage sans fil » (IP:port, pas celle d'association)", default="-")
    if address != "-":
        result = subprocess.run([adb, "connect", address], capture_output=True, text=True, errors="replace")
        say("  " + (result.stdout.strip() or result.stderr.strip()))


def install() -> None:
    title("3/3  Installation sur la montre")
    adb = find_adb()
    if not adb:
        say("adb introuvable : installe l'APK plus tard avec « adb install -r » (voir README).")
        return
    if not OUT_APK.exists():
        say("Pas d'APK à installer (compile d'abord).")
        return
    found = devices(adb)
    if not found and sys.stdin.isatty() and yes("Aucune montre connectée en adb. La connecter maintenant ?"):
        connect_watch(adb)
        found = devices(adb)
    if not found:
        say("Aucune montre connectée. Quand elle le sera (README > Installation) :")
        say(f'    "{adb}" install -r "{OUT_APK}"')
        return
    for device in found:
        say(f"Installation sur {device}…")
        result = subprocess.run([adb, "-s", device, "install", "-r", str(OUT_APK)], capture_output=True, text=True, errors="replace")
        say("  " + (result.stdout.strip() or result.stderr.strip()))


def main() -> int:
    # Les accents doivent survivre quand la sortie est redirigée vers un fichier ou un autre programme.
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(encoding="utf-8", errors="replace")
    parser = argparse.ArgumentParser(description="Mise en route de Traduction pour Wear OS")
    parser.add_argument("--reset", action="store_true", help="ressaisir la clé API")
    parser.add_argument("--no-key", action="store_true", help="ne pas demander de clé (elle se saisira sur la montre)")
    parser.add_argument("--check", action="store_true", help="vérifier la clé enregistrée, sans compiler ni installer")
    parser.add_argument("--no-build", action="store_true", help="ne pas compiler")
    parser.add_argument("--no-install", action="store_true", help="ne pas installer")
    args = parser.parse_args()

    sha1 = certificate_sha1()
    if args.check:
        key = read_key()
        if not key:
            say(f"Aucune clé dans {PROPS.name}.")
            return 1
        say(f"Vérification de la clé {masked(key)}…")
        return 0 if check_key(key, sha1) else 1

    if not args.no_key:
        configure_key(args.reset, sha1)
        if sha1:
            say()
            say("Pour que la clé ne serve qu'à cette app (conseillé, voir README) :")
            say(f"    nom du package   {PACKAGE}")
            say(f"    empreinte SHA-1  {sha1}")
    built = True
    if not args.no_build:
        built = build()
    if built and not args.no_install:
        install()
    say()
    return 0 if built else 1


if __name__ == "__main__":
    sys.exit(main())
