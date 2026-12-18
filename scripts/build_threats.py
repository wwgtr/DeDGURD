#!/usr/bin/env python3
"""
يبني قواعد التهديدات وعناوين Tor بصيغة مضغوطة (هاشات مرتبة) حتى تاخذ ذاكرة قليلة:
  threats.bin: b"DGTH1" u32 nDomains, int64[] FNV-1a(domain) مرتبة، u32 nIPv4, int32[] مرتبة
  tor.bin:     b"DGTR1" u32 n, int32[] IPv4 مرتبة
المصادر (كلها مفتوحة): HaGeZi TIF، abuse.ch URLhaus و Feodo Tracker، Tor Onionoo.
الاستخدام: build_threats.py OUT_DIR tif.txt urlhaus.txt feodo.txt onionoo.json
"""
import ipaddress, json, os, struct, sys

def fnv(s):
    h = 0xcbf29ce484222325
    for b in s.encode("utf-8"):
        h ^= b
        h = (h * 0x100000001b3) & 0xFFFFFFFFFFFFFFFF
    return h - (1 << 64) if h >= (1 << 63) else h

def signed32(v):
    return v - (1 << 32) if v >= (1 << 31) else v

def read(path):
    if not path or not os.path.exists(path):
        return []
    with open(path, encoding="utf-8", errors="replace") as f:
        return f.read().splitlines()

def domains_from(lines):
    out = set()
    for raw in lines:
        line = raw.split("#", 1)[0].strip()
        if not line:
            continue
        if line.startswith("!") or line.startswith("["):
            continue
        parts = line.split()
        host = parts[1] if len(parts) >= 2 and parts[0] in ("0.0.0.0", "127.0.0.1", "::") else parts[0]
        if "://" in host:  # رابط كامل (URLhaus)
            host = host.split("://", 1)[1].split("/", 1)[0].split(":", 1)[0]
        host = host.split("$", 1)[0]
        if host.startswith("||"):
            host = host[2:]
        host = host.rstrip("^").lower().strip(".")
        if host.startswith("*."):
            host = host[2:]
        if "." in host and host not in ("localhost",) and not host.replace(".", "").isdigit():
            out.add(host)
    return out

def ips_from(lines):
    out = set()
    for raw in lines:
        line = raw.split("#", 1)[0].strip()
        if not line:
            continue
        try:
            ip = ipaddress.ip_address(line.split()[0].split(":")[0] if line.count(":") == 1 else line.split()[0])
            if ip.version == 4:
                out.add(int(ip))
        except ValueError:
            pass
    return out

def main(out_dir, tif, urlhaus, feodo, onionoo):
    os.makedirs(out_dir, exist_ok=True)
    doms = domains_from(read(tif)) | domains_from(read(urlhaus))
    ips = ips_from(read(feodo))
    # URLhaus hostfile ممكن يحتوي عناوين IP بدل نطاقات
    for raw in read(urlhaus):
        line = raw.split("#", 1)[0].strip()
        if "://" not in line:
            continue
        host = line.split("://", 1)[1].split("/", 1)[0].split(":", 1)[0]
        try:
            ip = ipaddress.ip_address(host)
            if ip.version == 4: ips.add(int(ip))
        except ValueError:
            pass
    hs = sorted(fnv(d) for d in doms)
    iv = sorted(signed32(i) for i in ips)
    with open(os.path.join(out_dir, "threats.bin"), "wb") as o:
        o.write(b"DGTH1")
        o.write(struct.pack(">I", len(hs))); o.write(struct.pack(">%dq" % len(hs), *hs))
        o.write(struct.pack(">I", len(iv))); o.write(struct.pack(">%di" % len(iv), *iv))
    tor = set()
    if onionoo and os.path.exists(onionoo):
        try:
            data = json.load(open(onionoo, encoding="utf-8"))
            for r in data.get("relays", []):
                for a in r.get("a", []):
                    try:
                        ip = ipaddress.ip_address(a.strip("[]"))
                        if ip.version == 4: tor.add(int(ip))
                    except ValueError:
                        pass
        except Exception as e:
            print("onionoo parse failed:", e)
    tv = sorted(signed32(i) for i in tor)
    with open(os.path.join(out_dir, "tor.bin"), "wb") as o:
        o.write(b"DGTR1"); o.write(struct.pack(">I", len(tv))); o.write(struct.pack(">%di" % len(tv), *tv))
    print(f"threat domains={len(hs)} threat ips={len(iv)} tor relays={len(tv)}")
    print("fnv(example.com)=", fnv("example.com"))

if __name__ == "__main__":
    a = sys.argv[1:] + [None] * 5
    main(a[0], a[1], a[2], a[3], a[4])
