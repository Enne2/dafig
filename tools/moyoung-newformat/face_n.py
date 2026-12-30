"""Rebuild a MoYoung 'new' (api 0x23) face from the official Red Pulse sample.
Layout: 16B hdr | 01 01 + n*83 sets | elements | 00 00, pad0 to 4 | blobs (0xFF pad4) | preview | pad4
Blob order: dash, bg, s0..s4, t1c(3), s5,s6, w0..w8, preview.
Offsets patched: elem dash(2..6), elem bg(16..20), t1c owh at rel 107, weather owh at rel 172.
"""
import struct, sys
sys.path.insert(0, '/tmp/wc-src')
import moyface as m
D = open('/tmp/face_official.bin', 'rb').read()
API, FFFF, PV_OFF, PV_W, PV_H, DIG_OFF, EL_OFF = struct.unpack_from('<HHIHHHH', D, 0)
NSETS = (EL_OFF - DIG_OFF - 2) // 83
ELEM = bytes(D[EL_OFF:EL_OFF + 244])

def pad(buf, fill=0xFF):
    while len(buf) % 4:
        buf.append(fill)

def blobs_official():
    out = [('dash', D[848:856], 1, 1), ('bg', D[856:17884], 240, 240)]
    return out

def build(images=None, bg_img=None, preview_img=None):
    """images: dict (set,k)->PIL image replacing official ones. Returns bytes."""
    images = images or {}
    off = {}
    buf = bytearray()
    hlen = 16 + 2 + 83 * NSETS + len(ELEM) + 2
    while hlen % 4:
        hlen += 1
    buf.extend(b'\x00' * hlen)
    def put(name, img, w, h):
        pad(buf)
        off[name] = len(buf)
        buf.extend(m.encode_blob(img))
    # blobs in official order
    put('dash', m.decode_blob(D, 848, 1, 1), 1, 1)
    put('bg', bg_img or m.decode_blob(D, 856, 240, 240), 240, 240)
    for si in range(NSETS):
        if si == 5:
            for i in range(3):
                o, w, h = struct.unpack_from('<IHH', D, 706 + 8 * i)
                put(f't1c_{i}', m.decode_blob(D, o, w, h), w, h)
        for k in range(10):
            p = DIG_OFF + 2 + 83 * si
            o, w, h = struct.unpack_from('<IHH', D, p + 1 + 8 * k)
            img = images.get((si, k)) or m.decode_blob(D, o, w, h)
            put(f's{si}_{k}', img, w, h)
    for i in range(9):
        o, w, h = struct.unpack_from('<IHH', D, 771 + 8 * i)
        put(f'w{i}', m.decode_blob(D, o, w, h), w, h)
    pv = preview_img or m.decode_blob(D, PV_OFF, PV_W, PV_H)
    pad(buf)
    off['preview'] = len(buf)
    buf.extend(m.encode_blob(pv))
    pad(buf)
    # header area
    elem = bytearray(ELEM)
    # patch element offsets
    struct.pack_into('<I', elem, 2, off['dash'])
    struct.pack_into('<I', elem, 16, off['bg'])
    for i in range(3):
        struct.pack_into('<I', elem, 107 + 8 * i, off[f't1c_{i}'])
    for i in range(9):
        struct.pack_into('<I', elem, 172 + 8 * i, off[f'w{i}'])
    head = bytearray(16 + 2 + 83 * NSETS + len(elem) + 2)
    while len(head) % 4:
        head.append(0)
    struct.pack_into('<HHIHHHH', head, 0, API, FFFF, off['preview'], PV_W, PV_H, DIG_OFF,
                     16 + 2 + 83 * NSETS)
    head[16:18] = b'\x01\x01'
    for si in range(NSETS):
        p = 18 + 83 * si
        head[p] = si
        for k in range(10):
            o, w, h = struct.unpack_from('<IHH', D, DIG_OFF + 2 + 83 * si + 1 + 8 * k)
            struct.pack_into('<IHH', head, p + 1 + 8 * k, off[f's{si}_{k}'], w, h)
        struct.pack_into('<H', head, p + 81, struct.unpack_from('<H', D, DIG_OFF + 2 + 83 * si + 81)[0])
    e_start = 18 + 83 * NSETS
    head[e_start:e_start + len(elem)] = elem
    assert len(head) == hlen
    buf[0:hlen] = head
    return bytes(buf)

if __name__ == '__main__':
    rebuilt = build()
    print('rebuilt', len(rebuilt), 'official', len(D), 'identical:', rebuilt == D)
    if rebuilt != D:
        diffs = [i for i in range(min(len(rebuilt), len(D))) if rebuilt[i] != D[i]]
        print('diff count', len(diffs), 'first', diffs[:10])
        for i in diffs[:5]:
            print(i, hex(D[i]), hex(rebuilt[i]))
