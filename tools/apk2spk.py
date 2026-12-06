"""apk -> Sony .1.spk (same method as Sony-PMCA-RE's pmca/spk, using 'cryptography')."""
import sys, ast, re, struct
from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes
src = open(sys.argv[1]).read()  # path to Sony-PMCA-RE pmca/spk/constants.py (read as data)
n = int(re.search(r'^rsaModulus = (\d+)', src, re.M).group(1))
e = int(re.search(r'^rsaExponent = (\d+)', src, re.M).group(1))
enc_key = ast.literal_eval(re.search(r"^sampleSpkKey = (b'.*')$", src, re.M).group(1))
m = pow(int.from_bytes(enc_key, 'big'), e, n)
key = m.to_bytes((m.bit_length() + 7) // 8, 'big')
assert len(key) == 16, len(key)
apk = open(sys.argv[2], 'rb').read()
def pad(d, s=16):
    k = s - len(d) % s
    return d + bytes([k]) * k
enc = b''
for i in range(0, len(apk), 0x100000):
    c = Cipher(algorithms.AES(key), modes.ECB()).encryptor()
    enc += c.update(pad(apk[i:i+0x100000])) + c.finalize()
out = b'1spk' + struct.pack('<i', 0) + struct.pack('<i', len(enc_key)) + enc_key + enc
open(sys.argv[3], 'wb').write(out)
# round-trip check
body = out[12+len(enc_key):]; back = b''
for i in range(0, len(body), 0x100000 + 16):
    d = Cipher(algorithms.AES(key), modes.ECB()).decryptor()
    p = d.update(body[i:i+0x100000+16]) + d.finalize(); back += p[:-p[-1]]
print(len(out), 'roundtrip ok' if back == apk else 'ROUNDTRIP FAIL')
