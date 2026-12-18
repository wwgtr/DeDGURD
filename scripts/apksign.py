#!/usr/bin/env python3
"""
توقيع APK بنظام APK Signature Scheme v2 (ECDSA P-256 / SHA-256) بمفتاح PKCS12.
يشيل أي توقيع v2/v3 سابق ويحط توقيع جديد. الاستخدام:
  apksign.py in.apk out.apk key.p12 password
"""
import hashlib, struct, sys
from cryptography.hazmat.primitives.serialization import pkcs12, Encoding, PublicFormat
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import ec

MAGIC = b"APK Sig Block 42"
V2_ID = 0x7109871A
ALG = 0x0201          # ECDSA with SHA2-256
CHUNK = 1024 * 1024

def find_eocd(d):
    for i in range(len(d) - 22, max(-1, len(d) - 22 - 65536), -1):
        if d[i:i+4] == b"PK\x05\x06" and i + 22 + struct.unpack_from("<H", d, i + 20)[0] == len(d):
            return i
    raise SystemExit("EOCD not found")

def strip_sig(d):
    e = find_eocd(d)
    cd_off = struct.unpack_from("<I", d, e + 16)[0]
    cd_size = struct.unpack_from("<I", d, e + 12)[0]
    entries_end = cd_off
    if cd_off >= 32 and d[cd_off-16:cd_off] == MAGIC:
        size = struct.unpack_from("<Q", d, cd_off - 24)[0]
        entries_end = cd_off - size - 8
        assert struct.unpack_from("<Q", d, entries_end)[0] == size, "bad sig block"
    entries = d[:entries_end]
    cd = d[cd_off:cd_off + cd_size]
    eocd = bytearray(d[e:])
    struct.pack_into("<I", eocd, 16, len(entries))
    return entries, cd, bytes(eocd)

def chunk_digest(sections):
    chunks = []
    for s in sections:
        for i in range(0, len(s), CHUNK):
            c = s[i:i+CHUNK]
            chunks.append(hashlib.sha256(b"\xa5" + struct.pack("<I", len(c)) + c).digest())
    return hashlib.sha256(b"\x5a" + struct.pack("<I", len(chunks)) + b"".join(chunks)).digest()

def lp(b):  # length-prefixed (uint32 LE)
    return struct.pack("<I", len(b)) + b

def main(src, dst, p12, pw):
    d = open(src, "rb").read()
    names = d  # فحص توقيع v1
    if b"META-INF/MANIFEST.MF" in names and (b".SF" in names):
        print("warning: APK has v1 signature files (left untouched)")
    entries, cd, eocd = strip_sig(d)
    key, cert, _ = pkcs12.load_key_and_certificates(open(p12, "rb").read(), pw.encode())
    assert isinstance(key, ec.EllipticCurvePrivateKey), "need EC key"
    digest = chunk_digest([entries, cd, eocd])
    cert_der = cert.public_bytes(Encoding.DER)
    pub_der = cert.public_key().public_bytes(Encoding.DER, PublicFormat.SubjectPublicKeyInfo)
    digests = lp(lp(struct.pack("<I", ALG) + lp(digest)))
    certs = lp(lp(cert_der))
    attrs = lp(b"")
    signed_data = digests + certs + attrs
    sig = key.sign(signed_data, ec.ECDSA(hashes.SHA256()))
    sigs = lp(lp(struct.pack("<I", ALG) + lp(sig)))
    signer = lp(signed_data) + sigs + lp(pub_der)
    v2_value = lp(lp(signer))
    pair = struct.pack("<Q", 4 + len(v2_value)) + struct.pack("<I", V2_ID) + v2_value
    size = len(pair) + 8 + 16
    block = struct.pack("<Q", size) + pair + struct.pack("<Q", size) + MAGIC
    eocd2 = bytearray(eocd)
    struct.pack_into("<I", eocd2, 16, len(entries) + len(block))
    open(dst, "wb").write(entries + block + cd + bytes(eocd2))
    fp = hashlib.sha256(cert_der).hexdigest()
    print("signed:", dst, "cert sha256:", fp)

if __name__ == "__main__":
    main(*sys.argv[1:5])
