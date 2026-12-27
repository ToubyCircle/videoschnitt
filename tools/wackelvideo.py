"""Rechnet ein verwackeltes Fischaugen-Video mit Lagedaten wie von einer DJI O4, zum Testen der Stabilisierung."""
import struct, subprocess, sys
import cv2, numpy as np
W, H, FPS, N = 1280, 720, 30, 180
F, K, READ = 566.0, (0.05, -0.01, 0.004, -0.002), 0.012

def mul(a, b):
    return np.array([a[0]*b[0]-a[1]*b[1]-a[2]*b[2]-a[3]*b[3], a[0]*b[1]+a[1]*b[0]+a[2]*b[3]-a[3]*b[2],
                     a[0]*b[2]-a[1]*b[3]+a[2]*b[0]+a[3]*b[1], a[0]*b[3]+a[1]*b[2]-a[2]*b[1]+a[3]*b[0]])
def rot(x, y, z):
    a = (x*x+y*y+z*z) ** .5
    s = .5 if a < 1e-12 else np.sin(a/2)/a
    return np.array([np.cos(a/2), x*s, y*s, z*s])
def body(t):  # x vorn, y rechts, z unten
    return mul(mul(rot(0, 0, .02*np.sin(31*t)), rot(0, .025*np.sin(23*t+1), 0)), rot(.03*np.sin(27*t), 0, 0))
def mat(q):
    w, x, y, z = q
    return np.array([[1-2*(y*y+z*z), 2*(x*y-w*z), 2*(x*z+w*y)], [2*(x*y+w*z), 1-2*(x*x+z*z), 2*(y*z-w*x)], [2*(x*z-w*y), 2*(y*z+w*x), 1-2*(x*x+y*y)]])

# Welt als Panorama: Schachbrett mit unregelmaessigen Flecken
rng = np.random.default_rng(4)
pano = np.zeros((1500, 3000, 3), np.uint8)
for i in range(0, 1500, 75):
    for j in range(0, 3000, 75):
        pano[i:i+75, j:j+75] = (70, 90, 60) if (i+j)//75 % 2 else (150, 170, 160)
for _ in range(500):
    cv2.circle(pano, (int(rng.integers(3000)), int(rng.integers(1500))), int(rng.integers(8, 28)), [int(v) for v in rng.integers(0, 255, 3)], -1, cv2.LINE_AA)
u, v = np.meshgrid(np.arange(W), np.arange(H))
x, y = (u + .5 - W/2) / F, (v + .5 - H/2) / F
r = np.hypot(x, y); a = r.copy()
for _ in range(40): q = a*a; a -= (a*(1+q*(K[0]+q*(K[1]+q*(K[2]+q*K[3])))) - r) / 1.05
s = np.where(r < 1e-9, 1, np.sin(a) / np.maximum(r, 1e-9))
ray = np.stack([np.cos(a), x*s, y*s], -1)
enc = subprocess.Popen(['ffmpeg', '-v', 'error', '-y', '-f', 'rawvideo', '-pix_fmt', 'bgr24', '-s', f'{W}x{H}', '-r', str(FPS), '-i', '-', '-c:v', 'libx264', '-crf', '30', '-bf', '0',
                        '-pix_fmt', 'yuv420p', '-g', '30', '-movflags', '+faststart', '/tmp/wackel.mp4'], stdin=subprocess.PIPE)
for n in range(N):
    R = np.stack([mat(body(n/FPS + READ*((row+.5)/H - .5))) for row in range(H)])
    d = np.einsum('hij,hwj->hwi', R, ray)
    lon, lat = np.arctan2(d[..., 1], d[..., 0]), np.arcsin(np.clip(d[..., 2], -1, 1))
    enc.stdin.write(cv2.remap(pano, ((lon/(2*np.pi)+.5)*3000).astype(np.float32), ((lat/np.pi+.5)*1500).astype(np.float32), cv2.INTER_LINEAR).tobytes())
enc.stdin.close(); enc.wait()

def vi(v):
    o = b''
    while v > 127: o += bytes([v & 127 | 128]); v >>= 7
    return o + bytes([v])
num = lambda f, v: vi(f << 3) + vi(v)
flt = lambda f, v: vi(f << 3 | 5) + struct.pack('<f', v)
sub = lambda f, b: vi(f << 3 | 2) + vi(len(b)) + b
samples = []
for n in range(N):
    m = b''
    if n == 0: m += sub(1, sub(1, sub(1, b'dvtm_wm169.proto') + sub(10, b'DJI O4')) + sub(3, sub(1, struct.pack('<4f', *K))) + sub(4, num(1, int(READ*1e9))) + sub(8, flt(1, F)) + sub(9, num(1, 0)))
    att = num(1, 1) + num(2, n)
    for k in range(20):
        att += sub(3, b''.join(flt(i+1, float(c)) for i, c in enumerate(body((n + k/20) / FPS))))
    samples.append(m + sub(3, sub(1, num(1, n) + num(2, n * 33333)) + sub(3, sub(2, att + flt(4, 0.0)))))
box = lambda t, *p: struct.pack('>I', 8 + sum(map(len, p))) + t + b''.join(p)
ints = lambda *v: struct.pack(f'>{len(v)}I', *v)
old = open('/tmp/wackel.mp4', 'rb').read()
at = old.index(b'moov') - 4
size = struct.unpack('>I', old[at:at+4])[0]
start = len(old) + 8  # moov wird kopiert ans Ende gestellt, der alte Platz zu 'free'
meta = b''.join(samples)
identity = ints(0x10000, 0, 0, 0, 0x10000, 0, 0, 0, 0x40000000)
trak = box(b'trak', box(b'tkhd', ints(3, 0, 0, 3, 0, N * 1000 // FPS), bytes(16), identity, ints(0, 0)),
    box(b'mdia', box(b'mdhd', ints(0, 0, 0, FPS, N, 0x55c40000)), box(b'hdlr', ints(0, 0), b'meta', bytes(12), b'DJI meta\0'),
        box(b'minf', box(b'nmhd', ints(0)), box(b'dinf', box(b'dref', ints(0, 1), box(b'url ', ints(1)))),
            box(b'stbl', box(b'stsd', ints(0, 1), box(b'djmd', bytes(6), b'\0\1')), box(b'stts', ints(0, 1, N, 1)), box(b'stsc', ints(0, 1, 1, N, 1)),
                box(b'stsz', ints(0, 0, N, *map(len, samples))), box(b'stco', ints(0, 1, start))))))
moov = box(b'moov', old[at+8:at+size], trak)
open(sys.argv[1], 'wb').write(old[:at+4] + b'free' + old[at+8:] + box(b'mdat', meta) + moov)
