tap('Videos auswählen'); choose('wackel.mp4'); shows('Format des Films', 60); tap('Übernehmen'); check('Aufnahme da', shows('Video dazu', 60)); takeover()
# Musik aus dem Internet: ein Dienst auf diesem Rechner antwortet wie Openverse
import http.server, threading, urllib.parse
asked = []
class Service(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def do_GET(self):
        u = urllib.parse.urlparse(self.path); q = urllib.parse.parse_qs(u.query); asked.append(self.path)
        if u.path == '/lied': self.send_response(302); self.send_header('Location', '/datei/lied.m4a'); self.send_header('Content-Length', '0'); self.end_headers(); return
        if u.path == '/datei/lied.m4a':
            body = open('ci/lied.m4a', 'rb').read(); m = re.match(r'bytes=(\d+)-(\d*)', self.headers.get('Range') or ''); at = int(m[1]) if m else 0; end = int(m[2]) + 1 if m and m[2] else len(body)
            self.send_response(206 if m else 200); self.send_header('Accept-Ranges', 'bytes')
            if m: self.send_header('Content-Range', f'bytes {at}-{end - 1}/{len(body)}')
            self.send_header('Content-Type', 'audio/mp4'); self.send_header('Content-Length', str(end - at)); self.end_headers(); self.wfile.write(body[at:end]); return
        if q.get('q') == ['rock']: self.send_response(429); self.send_header('Content-Length', '0'); self.end_headers(); return
        page = int(q['page'][0]); songs = [('Nachtlauf', 'by'), ('Verboten', 'by-nc'), ('Freiflug', 'cc0')] if page == 1 else [('Zugabe', 'cc0')]
        out = {'result_count': 4, 'page_count': 2, 'page_size': 20, 'page': page, 'results': [{'id': f'lied-{page}-{i}', 'title': t, 'creator': 'Anna Beispiel', 'foreign_landing_url': 'https://example.org/lied', 'url': 'http://10.0.2.2:8765/lied', 'license': l,
               'license_version': '4.0', 'license_url': 'https://creativecommons.org/licenses/by/4.0/', 'source': 'jamendo', 'duration': 60000, 'filetype': 'm4a', 'filesize': None} for i, (t, l) in enumerate(songs)]}
        body = json.dumps(out).encode(); self.send_response(200); self.send_header('Content-Type', 'application/json'); self.send_header('Content-Length', str(len(body))); self.end_headers(); self.wfile.write(body)
threading.Thread(target=http.server.ThreadingHTTPServer(('0.0.0.0', 8765), Service).serve_forever, daemon=True).start()
shell('setprop', 'debug.gyrocut.musik', 'http://10.0.2.2:8765')
tap('Schnitt'); time.sleep(2); tap_tool('Musik'); tap('Freie Musik im Internet suchen'); time.sleep(2); photo('22-suche'); layout()
tap('Rock'); check('Fehler wird erklaert', shows('Zu viele Suchanfragen', 30))
clear(); tap('Drum and Bass'); check('Musiksuche', logged('Musiksuche 2', 60) and shows('Nachtlauf') and 'Verboten' not in text()); photo('22-treffer'); layout()
check('Suche richtig gestellt', any('q=drum+and+bass' in p and 'license=by,cc0,pdm' in p and 'category=music' in p for p in asked)); print('  ', asked[:3])
tap_start('Mehr anzeigen'); check('Mehr Lieder', logged('Musiksuche 3', 60) and shows('Zugabe'))
clear(); tap_start('Nachtlauf'); check('Vorhoeren', logged('Vorhoeren laeuft', 60)); photo('22-hoeren')
clear(); tap('Verwenden'); check('Lied geladen, Takt gefunden', logged('Takt 1', 120)); time.sleep(4)
tap('Gestalten'); time.sleep(2); check('Nachweis nur im Export', 'Musiknachweis' not in text())
tap('Export'); time.sleep(2); check('Nachweis steht neben Format', 'Musiknachweis' in text() and 'Format' in text() and 'Anna Beispiel' not in text()); photo('29-nachweis'); layout()
tap_tool('Musiknachweis'); check('Nachweis im Reiter Export', shows('Musik: „Nachtlauf“ von Anna Beispiel, https://example.org/lied, Lizenz: CC BY 4.0')); photo('29-nachweis-text'); tap('Kopieren'); time.sleep(3)
r = export('netz', nachweis='Musik: „Nachtlauf“ von Anna Beispiel, https://example.org/lied, Lizenz: CC BY 4.0')
if r: check('Lied aus dem Netz ist zu hoeren', r[3] > -40)
shell('setprop', 'debug.gyrocut.musik', '""')
shell('settings', 'put', 'system', 'accelerometer_rotation', '0'); shell('settings', 'put', 'system', 'user_rotation', '1'); time.sleep(5); photo('13-quer'); layout()
