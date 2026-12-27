"""Fasst die freien Objektivprofile (github.com/gyroflow/lens_profiles, CC0) zu einer kleinen Tabelle zusammen."""
import glob, json, sys
rows = {}
for f in sorted(glob.glob(sys.argv[1] + '/**/*.json', recursive=True)):
    try: p = json.load(open(f, encoding='utf8'))
    except Exception: continue
    fish = p.get('fisheye_params') or {}
    m, k, dim = fish.get('camera_matrix'), fish.get('distortion_coeffs'), p.get('calib_dimension')
    if not m or not k or not dim or len(k) != 4 or len(m) != 3: continue
    if p.get('distortion_model') not in (None, '', 'opencv_fisheye') or p.get('digital_lens') or p.get('asymmetrical'): continue
    if any((p.get('input_%s_stretch' % a) or 1) != 1 for a in ('horizontal', 'vertical')): continue
    w, h = dim['w'], dim['h']
    v = [m[0][0] / w, m[1][1] / h, m[0][2] / w, m[1][2] / h, *k]
    if not (0.1 < v[0] < 5 and all(abs(x) < 50 for x in v) and 0.3 < v[2] < 0.7 and 0.3 < v[3] < 0.7): continue
    name = ' '.join(' '.join(str(p.get(x) or '').split()) for x in ('camera_brand', 'camera_model', 'lens_model', 'camera_setting'))
    name = ' '.join(name.split()).replace('\t', ' ')
    if len(name) < 4: continue
    ratio = '4:3' if abs(w / h - 4 / 3) < .03 else '16:9' if abs(w / h - 16 / 9) < .03 else '%.2f' % (w / h)
    key = (name, ratio, h)
    err = fish.get('RMS_error') or 9
    if key not in rows or err < rows[key][0]: rows[key] = (err, [name, '%dp %s' % (h, ratio), '%.5f' % (w / h)] + ['%.5g' % x for x in v] + ['%.3g' % (p.get('frame_readout_time') or 0)])
out = open(sys.argv[2], 'w', encoding='utf8')
for k in sorted(rows, key=lambda k: (k[0].lower(), k[1], k[2])): out.write('\t'.join(rows[k][1]) + '\n')
print(len(rows))
