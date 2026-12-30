"""python3 build.py A|B|C : writes ui/pdf.ico, res/pdf.ico and res/pdf.icns"""
import sys, io, struct, shutil; from make import at, R
k = sys.argv[1]; S = (16, 20, 24, 32, 40, 48, 64, 128, 256); d = []
for s in S: b = io.BytesIO(); at(k, s).save(b, 'PNG'); d.append(b.getvalue())
o = struct.pack('<HHH', 0, 1, len(S)); p = 6 + 16 * len(S)
for s, x in zip(S, d): o += struct.pack('<BBBBHHII', s % 256, s % 256, 0, 0, 1, 32, len(x), p); p += len(x)
open(R + 'pdf.ico', 'wb').write(o + b''.join(d)); shutil.copy(R + 'pdf.ico', R + '../ui/pdf.ico'); body = b''
for t, s in ((b'icp4', 16), (b'icp5', 32), (b'ic11', 32), (b'ic12', 64), (b'ic07', 128), (b'ic13', 256), (b'ic08', 256), (b'ic14', 512), (b'ic09', 512), (b'ic10', 1024)): b = io.BytesIO(); at(k, s).save(b, 'PNG'); body += t + struct.pack('>I', 8 + len(b.getvalue())) + b.getvalue()
open(R + 'pdf.icns', 'wb').write(b'icns' + struct.pack('>I', 8 + len(body)) + body)
