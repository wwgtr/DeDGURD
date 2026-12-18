#!/usr/bin/env python3
"""
يبني قاعدة بيانات مضغوطة (IP -> مالك الشبكة ASN + الدولة) من ملف iptoasn.com
ip2asn-combined.tsv.gz (رخصة PDDL، ملكية عامة).

الصيغة (big-endian):
  b"DGDB1"
  u32 nOrg  ثم لكل منظمة: u32 asn, 2 bytes cc, u16 len, utf8 name
  u32 n4    ثم starts[u32*n4], ends[u32*n4], idx[u32*n4]
  u32 n6    ثم starts[u64*n6], ends[u64*n6], idx[u32*n6]   (أعلى 64 بت من IPv6)
"""
import gzip, ipaddress, struct, sys

def main(src, dst):
    orgs, org_idx = [], {}
    v4, v6 = [], []
    opener = gzip.open if src.endswith(".gz") else open
    with opener(src, "rt", encoding="utf-8", errors="replace") as f:
        for line in f:
            p = line.rstrip("\n").split("\t")
            if len(p) < 5:
                continue
            try:
                asn = int(p[2])
            except ValueError:
                continue
            if asn == 0:
                continue
            cc = (p[3] or "--")[:2].upper()
            if cc in ("NO", "NONE", "") or len(cc) != 2:
                cc = "--" if cc != "NO" else "NO"
            name = p[4].strip()[:80]
            key = (asn, cc, name)
            i = org_idx.get(key)
            if i is None:
                i = org_idx[key] = len(orgs)
                orgs.append(key)
            try:
                a = ipaddress.ip_address(p[0]); b = ipaddress.ip_address(p[1])
            except ValueError:
                continue
            if a.version == 4:
                v4.append((int(a), int(b), i))
            else:
                v6.append((int(a) >> 64, int(b) >> 64, i))

    def merge(rows):
        rows.sort()
        out = []
        for s, e, i in rows:
            if out and out[-1][2] == i and out[-1][1] + 1 >= s:
                if e > out[-1][1]:
                    out[-1][1] = e
            elif out and s <= out[-1][1]:
                # تداخل: نخلي الجزء الجديد يبدي بعد السابق
                if e > out[-1][1]:
                    out.append([out[-1][1] + 1, e, i])
            else:
                out.append([s, e, i])
        return out

    v4 = merge(v4); v6 = merge(v6)
    with open(dst, "wb") as o:
        o.write(b"DGDB1")
        o.write(struct.pack(">I", len(orgs)))
        for asn, cc, name in orgs:
            nb = name.encode("utf-8")
            o.write(struct.pack(">I2sH", asn, cc.encode("ascii", "replace")[:2].ljust(2, b"-"), len(nb)))
            o.write(nb)
        o.write(struct.pack(">I", len(v4)))
        o.write(struct.pack(">%dI" % len(v4), *[r[0] for r in v4]))
        o.write(struct.pack(">%dI" % len(v4), *[r[1] for r in v4]))
        o.write(struct.pack(">%dI" % len(v4), *[r[2] for r in v4]))
        o.write(struct.pack(">I", len(v6)))
        o.write(struct.pack(">%dQ" % len(v6), *[r[0] for r in v6]))
        o.write(struct.pack(">%dQ" % len(v6), *[r[1] for r in v6]))
        o.write(struct.pack(">%dI" % len(v6), *[r[2] for r in v6]))
    print(f"orgs={len(orgs)} v4={len(v4)} v6={len(v6)}")

if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
