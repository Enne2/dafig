"""Build a new 'Digital Arc green' face from the official Red Pulse structure."""
import sys, struct
from PIL import Image, ImageDraw
sys.path.insert(0, '/tmp')
sys.path.insert(0, '/tmp/wc-src')
import face_n

BG = (6, 16, 6); INK = (126, 231, 135); ACC = (63, 185, 80); DIM = (111, 168, 126)

def recolor(img, ink=INK, acc=ACC):
    """white/gray -> ink ramp; red -> acc ramp; transparent stays transparent"""
    out = img.copy()
    px = out.load()
    w, h = out.size
    for y in range(h):
        for x in range(w):
            r, g, b, a = px[x, y]
            if a < 10:
                px[x, y] = (0, 0, 0, 0)
                continue
            if r > g + 50 and r > b + 50:      # red accent
                k = r / 255.0
                px[x, y] = (int(acc[0] * k), int(acc[1] * k), int(acc[2] * k), a)
            else:                               # white/gray -> ink scaled
                l = max(r, g, b) / 255.0
                px[x, y] = (int(ink[0] * l), int(ink[1] * l), int(ink[2] * l), a)
    return out

def new_bg():
    im = Image.new('RGBA', (240, 240), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    d.ellipse([0, 0, 239, 239], fill=BG + (255,))
    # ring ticks (like official: 60 ticks, major every 5)
    import math
    for i in range(60):
        a = i / 60.0 * 2 * math.pi
        r1, r2 = 108, 116
        if i % 5 == 0:
            r1, r2 = 104, 116
            col = ACC + (255,)
            wd = 2
        else:
            col = DIM + (255,)
            wd = 1
        x1, y1 = 120 + math.cos(a) * r1, 120 + math.sin(a) * r1
        x2, y2 = 120 + math.cos(a) * r2, 120 + math.sin(a) * r2
        d.line([x1, y1, x2, y2], fill=col, width=wd)
    # flame ring at kcal position (69,96)
    d.ellipse([52, 79, 86, 113], outline=ACC + (255,), width=2)
    # small flame
    d.polygon([(69, 88), (75, 99), (69, 105), (63, 99)], fill=DIM + (255,))
    # lightning for battery (69,39)
    d.polygon([(56, 26), (62, 26), (58, 36), (64, 36), (56, 50), (59, 40), (53, 40)], fill=DIM + (255,))
    # shoe for steps (65,169)
    d.rectangle([56, 160, 72, 170], fill=DIM + (255,))
    return im

def render_preview(bg, sets):
    """simple 140x140 mock: bg scaled + time digits from sets 6/5 at official positions"""
    pv = bg.resize((140, 140), Image.LANCZOS)
    sc = 140.0 / 240.0
    def put(si, digit, x, y):
        im = sets[si]['imgs'][int(digit)].resize(
            (max(1, int(round(sets[si]['imgs'][int(digit)].width * sc))),
             max(1, int(round(sets[si]['imgs'][int(digit)].height * sc)))))
        pv.alpha_composite(im, (int(x * sc), int(y * sc)))
    put(6, '1', 115, 34); put(6, '0', 160, 34)
    put(5, '0', 116, 123); put(5, '9', 161, 123)
    put(0, '7', 60, 96); put(0, '8', 68, 96); put(0, '5', 76, 96)
    put(3, '1', 55, 39); put(3, '0', 63, 39); put(3, '0', 71, 39)
    put(1, '2', 43, 140); put(1, '8', 55, 140)
    put(1, '0', 77, 140); put(1, '9', 89, 140)
    put(2, '1', 65, 169); put(2, '6', 73, 169); put(2, '3', 81, 169)
    put(2, '5', 89, 169); put(2, '8', 97, 169)
    put(4, '2', 63, 190); put(4, '8', 71, 190)
    return pv

if __name__ == '__main__':
    import moyface as mf
    sets = []
    n = face_n.NSETS
    for si in range(n):
        imgs = []
        for k in range(10):
            o, w, h = struct.unpack_from('<IHH', face_n.D, face_n.DIG_OFF + 2 + 83 * si + 1 + 8 * k)
            imgs.append(mf.decode_blob(face_n.D, o, w, h))
        sets.append(imgs)
    new_sets = {}
    for si in range(n):
        for k in range(10):
            new_sets[(si, k)] = recolor(sets[si][k])
    bg = new_bg()
    pv = render_preview(bg, [{'imgs': s} for s in sets])
    data = face_n.build(images=new_sets, bg_img=bg, preview_img=pv)
    open('/tmp/face_new.bin', 'wb').write(data)
    bg.save('/tmp/face_new_bg.png'); pv.save('/tmp/face_new_preview.png')
    print('face_new.bin', len(data))
