# Viele Exporte mit und ohne Nachlauf, um Haenger der Decoder zuzuordnen
if os.environ['TEIL'] == 'probeohne': shell('setprop', 'debug.gyrocut.nachlauf', 'aus')
tap('Videos auswählen'); choose('flug-eins.mp4'); shows('Format des Films', 30); tap('Übernehmen'); check('Aufnahme', shows('/ 0:20,0', 30)); time.sleep(3); tap_tool('Video dazu'); choose('flug-zwei.mp4'); check('Zweite Aufnahme', shows('/ 0:32,0', 30)); time.sleep(3); takeover()
tap('Schnitt'); time.sleep(3); clear(); tap('Musik'); time.sleep(1); tap('Eigene Datei'); choose('lied.m4a'); check('Takt', logged('Takt 120', 120)); time.sleep(4)
clear(); tap_tool('Zum Takt schneiden')
row = [b for t, b in screen() if t.startswith('Länge höchstens')][0]; shell('input', 'tap', '420', str(row[3] + 55)); time.sleep(1)
b = [b for t, b in screen() if t == 'Schnitttempo'][0]; shell('input', 'tap', str(b[0] + 50 + (b[2] - b[0] - 100) // 3), str((b[1] + b[3]) // 2)); time.sleep(1); tap('Schneiden'); check('Taktschnitt', logged('Taktschnitt', 120)); time.sleep(5)
again = []
for n in range(10):
    began = time.time(); r = export(f'probe{n}'); again.append(sum('Neuer Versuch' in l for l in log())); print(f'   Export {n}: {time.time() - began:.0f} s, neue Versuche {again[-1]}', flush=True)
    if not r: tap('OK'); time.sleep(3)
print('   Versuche', os.environ['TEIL'], again)
