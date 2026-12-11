#!/usr/bin/env python3
"""Un faux Google Cloud pour essayer l'app sans clé API (émulateur ou montre en Wi-Fi).

    python tools/mock_google.py [--port 8787] [--key AIza...]

Puis lancer la version debug de l'app en la pointant dessus :

    adb shell am start -n com.ddc.wear.translate/.MainActivity \
        --es base_url http://10.0.2.2:8787 --es api_key AIzaSyA1234567890abcdefghijklmnopqrstuv

Il répond comme les vraies API (mêmes chemins, mêmes JSON, mêmes erreurs) :
  POST /language/translate/v2            traduction (quelques phrases connues, sinon « [xx] texte »)
  GET  /language/translate/v2/languages  liste des langues
  POST /v1/speech:recognize              reconnaissance vocale (renvoie toujours la même phrase)
  POST /v1/text:synthesize               synthèse vocale (un bip)
  GET  /v1/voices                        liste des voix

Pour simuler une panne : GET /__mode?translation=api_disabled (ou billing, quota, restricted,
server, slow, ok) ; pareil avec speech= et voice=.

Sans clé, l'app passe par le service web gratuit, imité ici aussi :
  GET/POST /translate_a/single        traduction sans clé ; GET /__mode?web=refused pour le refus (429)
"""
import argparse
import base64
import json
import math
import struct
import time
import wave
import io
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

PHRASES = [
    {"fr": "Où se trouve la gare ?", "en": "Where is the train station?", "es": "¿Dónde está la estación de tren?",
     "de": "Wo ist der Bahnhof?", "it": "Dov'è la stazione ferroviaria?", "ja": "駅はどこですか？"},
    {"fr": "Bonjour, je voudrais un café s'il vous plaît", "en": "Hello, I would like a coffee please",
     "es": "Hola, quisiera un café por favor", "de": "Hallo, ich hätte gerne einen Kaffee",
     "it": "Buongiorno, vorrei un caffè per favore", "ja": "こんにちは、コーヒーをお願いします"},
    {"fr": "Combien ça coûte ?", "en": "How much does it cost?", "es": "¿Cuánto cuesta?",
     "de": "Wie viel kostet das?", "it": "Quanto costa?", "ja": "いくらですか？"},
    {"fr": "Merci beaucoup", "en": "Thank you very much", "es": "Muchas gracias", "de": "Vielen Dank",
     "it": "Grazie mille", "ja": "どうもありがとうございます"},
    {"fr": "Bonjour", "en": "Hello", "es": "Hola", "de": "Hallo", "it": "Buongiorno", "ja": "こんにちは"},
]

LANGUAGES = {
    "fr": {"af": "Afrikaans", "sq": "Albanais", "de": "Allemand", "en": "Anglais", "ar": "Arabe", "zh-CN": "Chinois (simplifié)",
           "zh-TW": "Chinois (traditionnel)", "ko": "Coréen", "es": "Espagnol", "fr": "Français", "el": "Grec", "iw": "Hébreu",
           "it": "Italien", "ja": "Japonais", "nl": "Néerlandais", "pl": "Polonais", "pt": "Portugais", "ru": "Russe",
           "tr": "Turc", "uk": "Ukrainien", "zu": "Zoulou", "yue": "Cantonais"},
    "en": {"af": "Afrikaans", "sq": "Albanian", "de": "German", "en": "English", "ar": "Arabic", "zh-CN": "Chinese (Simplified)",
           "zh-TW": "Chinese (Traditional)", "ko": "Korean", "es": "Spanish", "fr": "French", "el": "Greek", "iw": "Hebrew",
           "it": "Italian", "ja": "Japanese", "nl": "Dutch", "pl": "Polish", "pt": "Portuguese", "ru": "Russian",
           "tr": "Turkish", "uk": "Ukrainian", "zu": "Zulu", "yue": "Cantonese"},
}

ERRORS = {
    "invalid_key": (400, {"error": {"code": 400, "message": "API key not valid. Please pass a valid API key.", "status": "INVALID_ARGUMENT",
                                    "details": [{"@type": "type.googleapis.com/google.rpc.ErrorInfo", "reason": "API_KEY_INVALID", "domain": "googleapis.com"}]}}),
    "no_key": (403, {"error": {"code": 403, "message": "Method doesn't allow unregistered callers (callers without established identity). Please use API Key or other form of API consumer identity to call this API.", "status": "PERMISSION_DENIED"}}),
    "api_disabled": (403, {"error": {"code": 403, "message": "Cloud Translation API has not been used in project 123456 before or it is disabled. Enable it by visiting https://console.developers.google.com/apis/api/translate.googleapis.com/overview?project=123456 then retry.", "status": "PERMISSION_DENIED",
                                     "details": [{"@type": "type.googleapis.com/google.rpc.ErrorInfo", "reason": "SERVICE_DISABLED", "domain": "googleapis.com"}]}}),
    "billing": (403, {"error": {"code": 403, "message": "This API method requires billing to be enabled. Please enable billing on project #123456.", "status": "PERMISSION_DENIED",
                                "details": [{"@type": "type.googleapis.com/google.rpc.ErrorInfo", "reason": "BILLING_DISABLED", "domain": "googleapis.com"}]}}),
    "restricted": (403, {"error": {"code": 403, "message": "Requests to this API translate.googleapis.com method google.cloud.translate.v2.TranslateService.TranslateText are blocked.", "status": "PERMISSION_DENIED",
                                   "details": [{"@type": "type.googleapis.com/google.rpc.ErrorInfo", "reason": "API_KEY_SERVICE_BLOCKED", "domain": "googleapis.com"}]}}),
    "quota": (429, {"error": {"code": 429, "message": "Quota exceeded for quota metric 'v2 and v3 general model characters'.", "status": "RESOURCE_EXHAUSTED"}}),
    "server": (503, {"error": {"code": 503, "message": "The service is currently unavailable.", "status": "UNAVAILABLE"}}),
}

MODES = {"translation": "ok", "speech": "ok", "voice": "ok", "web": "ok"}
STATE = {"key": ""}


def norm(text):
    return text.strip().lower().rstrip(".!? ")


def translate(text, source, target):
    for phrase in PHRASES:
        for language, sentence in phrase.items():
            if norm(sentence) == norm(text) and (source is None or source == language):
                return phrase.get(target, f"[{target}] {text}"), language
    return f"[{target}] {text}", source or "en"


def beep():
    """Une seconde de son, en WAV (le lecteur de la montre s'en accommode aussi bien que du MP3)."""
    out = io.BytesIO()
    with wave.open(out, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(16000)
        frames = b"".join(
            struct.pack("<h", int(9000 * math.sin(2 * math.pi * 440 * i / 16000) * min(1, i / 800, (16000 - i) / 800)))
            for i in range(16000)
        )
        w.writeframes(frames)
    return base64.b64encode(out.getvalue()).decode()


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        print(time.strftime("%H:%M:%S"), self.command, self.path.split("?")[0], "->", args[1] if len(args) > 1 else "", flush=True)

    def answer(self, code, payload):
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=UTF-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def gate(self, service):
        """Clé puis panne simulée ; True quand la requête peut continuer."""
        key = self.headers.get("X-Goog-Api-Key", "")
        if not key:
            self.answer(*ERRORS["no_key"])
            return False
        if STATE["key"] and key != STATE["key"]:
            self.answer(*ERRORS["invalid_key"])
            return False
        mode = MODES[service]
        if mode == "slow":
            time.sleep(4)
        elif mode != "ok":
            self.answer(*ERRORS[mode])
            return False
        return True

    def body(self):
        length = int(self.headers.get("Content-Length", "0"))
        return json.loads(self.rfile.read(length) or b"{}")

    def web(self, query):
        mode = MODES["web"]
        if mode == "refused":
            body = b"<html><head><title>Sorry...</title></head><body>unusual traffic</body></html>"
            self.send_response(429)
            self.send_header("Content-Type", "text/html; charset=UTF-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        text = query.get("q", [""])[0]
        source = query.get("sl", ["auto"])[0]
        target = query.get("tl", ["en"])[0]
        translated, detected = translate(text, None if source == "auto" else source, target)
        time.sleep(0.4)
        self.answer(200, [[[translated, text, None, None, 10]], None, detected if source == "auto" else source])

    def do_GET(self):
        url = urlparse(self.path)
        query = parse_qs(url.query)
        if url.path == "/__mode":
            for service, mode in query.items():
                if service in MODES and (mode[0] in ERRORS or mode[0] in ("ok", "slow", "refused")):
                    MODES[service] = mode[0]
            self.answer(200, MODES)
        elif url.path == "/language/translate/v2/languages":
            if not self.gate("translation"):
                return
            target = query.get("target", [None])[0]
            names = LANGUAGES.get(target)
            if target and names is None:
                self.answer(400, {"error": {"code": 400, "message": "Invalid Value", "status": "INVALID_ARGUMENT"}})
                return
            codes = LANGUAGES["en"].keys()
            self.answer(200, {"data": {"languages": [
                {"language": code, **({"name": names[code]} if names else {})} for code in codes
            ]}})
        elif url.path == "/translate_a/single":
            # Le service web sans clé (« moteur B ») : même réponse que translate.googleapis.com.
            self.web(query)
        elif url.path == "/v1/voices":
            if self.gate("voice"):
                self.answer(200, {"voices": [{"languageCodes": ["en-US"], "name": "en-US-Standard-A"}]})
        else:
            self.answer(404, {"error": {"code": 404, "message": "Not found", "status": "NOT_FOUND"}})

    def do_POST(self):
        url = urlparse(self.path)
        if url.path == "/translate_a/single":
            length = int(self.headers.get("Content-Length", "0"))
            form = parse_qs(self.rfile.read(length).decode("utf-8"))
            self.web({**parse_qs(url.query), **form})
            return
        data = self.body()
        if url.path == "/language/translate/v2":
            if not self.gate("translation"):
                return
            texts = data.get("q") or []
            target = data.get("target")
            source = data.get("source")
            if isinstance(texts, str):
                texts = [texts]
            if not target or not texts:
                self.answer(400, {"error": {"code": 400, "message": "Required Text", "status": "INVALID_ARGUMENT"}})
                return
            if source and source == target:
                self.answer(400, {"error": {"code": 400, "message": "Bad language pair: {0}", "status": "INVALID_ARGUMENT"}})
                return
            translations = []
            for text in texts:
                translated, detected = translate(text, source, target)
                item = {"translatedText": translated}
                if not source:
                    item["detectedSourceLanguage"] = detected
                translations.append(item)
            time.sleep(0.4)
            self.answer(200, {"data": {"translations": translations}})
        elif url.path == "/v1/speech:recognize":
            if not self.gate("speech"):
                return
            if not (data.get("audio") or {}).get("content"):
                self.answer(400, {"error": {"code": 400, "message": "RecognitionAudio not set.", "status": "INVALID_ARGUMENT"}})
                return
            language = (data.get("config") or {}).get("languageCode", "")
            sentence = PHRASES[0].get(language.split("-")[0], PHRASES[0]["en"])
            self.answer(200, {"results": [{"alternatives": [{"transcript": sentence, "confidence": 0.93}]}]})
        elif url.path == "/v1/text:synthesize":
            if self.gate("voice"):
                self.answer(200, {"audioContent": beep()})
        else:
            self.answer(404, {"error": {"code": 404, "message": "Not found", "status": "NOT_FOUND"}})


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--port", type=int, default=8787)
    parser.add_argument("--key", default="", help="seule clé acceptée (par défaut : toutes)")
    args = parser.parse_args()
    STATE["key"] = args.key
    server = ThreadingHTTPServer(("0.0.0.0", args.port), Handler)
    print(f"Faux Google Cloud sur http://0.0.0.0:{args.port} (Ctrl+C pour arrêter)", flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
