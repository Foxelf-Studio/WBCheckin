"""Extract the largest RT_ICON/RT_GROUP_ICON image from a Windows PE (.exe) file.

Pure-stdlib PE resource walker: no external tooling, no code execution of the target.
Outputs a .ico plus per-image PNGs (via Pillow when available).
"""
import struct
import sys
import os

def read_pe(path):
    data = open(path, "rb").read()
    if data[:2] != b"MZ":
        raise SystemExit("not a PE file")
    e_lfanew = struct.unpack_from("<I", data, 0x3C)[0]
    if data[e_lfanew:e_lfanew + 4] != b"PE\0\0":
        raise SystemExit("missing PE signature")
    coff = e_lfanew + 4
    num_sections, = struct.unpack_from("<H", data, coff + 2)
    opt_size, = struct.unpack_from("<H", data, coff + 16)
    opt = coff + 20
    magic, = struct.unpack_from("<H", data, opt)
    # Data directories start after the 24-byte COFF-standard fields plus the
    # 88-byte (PE32+) / 68-byte (PE32) Windows-specific fields; resource is #2.
    dd = opt + (112 if magic == 0x20B else 96)
    res_rva, res_size = struct.unpack_from("<II", data, dd + 2 * 8)
    sections = []
    sec = opt + opt_size
    for i in range(num_sections):
        base = sec + i * 40
        vsize, vaddr, rawsize, rawptr = struct.unpack_from("<IIII", data, base + 8)
        sections.append((vaddr, vsize, rawptr, rawsize))
    return data, res_rva, res_size, sections

def rva_to_off(rva, sections):
    for vaddr, vsize, rawptr, rawsize in sections:
        if vaddr <= rva < vaddr + max(vsize, rawsize):
            return rawptr + (rva - vaddr)
    return None

def parse_resources(data, res_rva, res_size, sections):
    base = rva_to_off(res_rva, sections)
    if base is None:
        return {}

    def entries(dir_off):
        chars, ts, maj, mnr, n_named, n_id = struct.unpack_from("<IIHHHH", data, dir_off)
        out = []
        p = dir_off + 16
        for _ in range(n_named + n_id):
            name, target = struct.unpack_from("<II", data, p)
            p += 8
            out.append((name, target))
        return out

    found = {}
    for name, target in entries(base):
        if not (target & 0x80000000):
            continue
        type_id = name & 0xFFFF
        type_dir = base + (target & 0x7FFFFFFF)
        for lname, ltarget in entries(type_dir):
            if not (ltarget & 0x80000000):
                continue
            name_dir = base + (ltarget & 0x7FFFFFFF)
            for lid, idtarget in entries(name_dir):
                # Leaf entries point straight at IMAGE_RESOURCE_DATA_ENTRY; the
                # high bit is only used for intermediate directories.
                data_entry = base + (idtarget & 0x7FFFFFFF)
                data_rva, data_size, cp, _ = struct.unpack_from("<IIII", data, data_entry)
                off = rva_to_off(data_rva, sections)
                if off is None:
                    continue
                found.setdefault(type_id, {})[(lname & 0xFFFF)] = data[off:off + data_size]
    return found

def parse_group_icon(blob):
    """RT_GROUP_ICON -> list of (width, height, colorcount, planes, bitcount, bytes, id)."""
    reserved, itype, count = struct.unpack_from("<HHH", blob, 0)
    items = []
    for i in range(count):
        w, h, cc, r, planes, bpp, size, rid = struct.unpack_from("<BBBBHHIH", blob, 6 + i * 14)
        items.append({"w": w or 256, "h": h or 256, "bpp": bpp, "size": size, "id": rid})
    return items

def build_ico(images):
    """images: list of dicts with w,h,bpp,data -> ICO bytes."""
    header = struct.pack("<HHH", 0, 1, len(images))
    offset = 6 + 16 * len(images)
    dirs = b""
    payload = b""
    for img in images:
        w = 0 if img["w"] >= 256 else img["w"]
        h = 0 if img["h"] >= 256 else img["h"]
        dirs += struct.pack("<BBBBHHII", w, h, 0, 0, 1, img["bpp"], len(img["data"]), offset)
        offset += len(img["data"])
        payload += img["data"]
    return header + dirs + payload

def main():
    exe = sys.argv[1]
    outdir = sys.argv[2]
    os.makedirs(outdir, exist_ok=True)
    data, res_rva, res_size, sections = read_pe(exe)
    res = parse_resources(data, res_rva, res_size, sections)
    icons = res.get(3, {})
    groups = res.get(14, {})
    print(f"icon images: {sorted(icons)}, groups: {sorted(groups)}")
    if not icons:
        raise SystemExit("no RT_ICON found")
    group = groups[min(groups)] if groups else None
    if group:
        items = parse_group_icon(group)
        picked = []
        for it in items:
            blob = icons.get(it["id"])
            if blob:
                picked.append({"w": it["w"], "h": it["h"], "bpp": it["bpp"], "data": blob})
        picked.sort(key=lambda x: x["w"] * x["h"], reverse=True)
        ico = build_ico(picked)
        open(os.path.join(outdir, "app.ico"), "wb").write(ico)
        print("wrote app.ico with", [(p['w'], p['h'], p['bpp']) for p in picked])
        best = picked[0]
        open(os.path.join(outdir, f"icon-{best['w']}.bin"), "wb").write(best["data"])
        print("best image:", best["w"], "x", best["h"], "bytes", len(best["data"]))
        # PNG payload passthrough when the resource is already PNG-compressed
        if best["data"][:8] == b"\x89PNG\r\n\x1a\n":
            open(os.path.join(outdir, "app-icon.png"), "wb").write(best["data"])
            print("resource is PNG; wrote app-icon.png")

if __name__ == "__main__":
    main()
