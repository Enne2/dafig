"""Codec for the 'new' Moyoung/Da Fit face format (api 0x23), as sent by DA Fit.

Layout (little endian):
  0   u16 api_ver (0x23)   2 u16 0xffff
  4   preview OWH: u32 offset, u16 w, u16 h
  12  u16 digits_offset (0 = none)   14 u16 elements_offset (16)
  16  elements...(each starts 01 <etype>), terminated by 00 00
  ...  image blobs: row table (h*4 bytes) + RLE rows; preview blob last

Image blob: per row, a u16 offset-low and u16 (len<<5 | offset_hi5); offsets are
relative to the blob start (the row table counts). Row data is control-byte RLE of
3-byte pixels [alpha, RGB565 high byte, RGB565 low byte]:
  cmd & 0x80  -> repeat next pixel (cmd & 0x7f) times;  else cmd literal pixels.
Derived from extrathundertool (GPL-2.0+) and the captured DA Fit dial.
"""
import struct

from PIL import Image


def px_to_bytes(a, r, g, b):
    v = ((r >> 3) << 11) | ((g >> 2) << 5) | (b >> 3)
    return bytes([a, v >> 8, v & 0xFF])


def bytes_to_px(p):
    v = (p[1] << 8) | p[2]
    r = ((v >> 11) & 31) << 3
    g = ((v >> 5) & 63) << 2
    b = (v & 31) << 3
    return p[0], r | (r >> 5), g | (g >> 6), b | (b >> 5)


def decode_blob(d, off, w, h):
    """Return an RGBA PIL image from the blob at `off`."""
    img = Image.new("RGBA", (w, h))
    px = img.load()
    for y in range(h):
        lo, sz = struct.unpack_from("<HH", d, off + 4 * y)
        start = lo + ((sz & 0x1F) << 16)
        length = sz >> 5
        row = d[off + start: off + start + length]
        i = x = 0
        while i < len(row):
            cmd = row[i]
            i += 1
            if cmd & 0x80:
                p = bytes_to_px(row[i:i + 3])
                i += 3
                for _ in range(cmd & 0x7F):
                    px[x, y] = (p[1], p[2], p[3], p[0])
                    x += 1
            else:
                for _ in range(cmd):
                    p = bytes_to_px(row[i:i + 3])
                    i += 3
                    px[x, y] = (p[1], p[2], p[3], p[0])
                    x += 1
    return img


def encode_blob(img: Image.Image) -> bytes:
    """RGBA image -> row table + RLE rows (same scheme as DA Fit's files)."""
    img = img.convert("RGBA")
    w, h = img.size
    px = img.load()
    header = bytearray()
    body = bytearray()
    offset = h * 4
    for y in range(h):
        # alpha 0 pixels are normalised so runs compress well
        pix = []
        for x in range(w):
            r, g, b, a = px[x, y]
            if a == 0:
                r = g = b = 0
            pix.append(px_to_bytes(a, r, g, b))
        row = bytearray()
        i = 0
        while i < w:
            j = i
            while j + 1 < w and pix[j + 1] == pix[i] and j - i < 126:
                j += 1
            run = j - i + 1
            if run >= 3:
                row.append(0x80 | run)
                row += pix[i]
                i += run
            else:
                k = i
                lit = []
                while k < w and len(lit) < 127:
                    if k + 2 < w and pix[k] == pix[k + 1] == pix[k + 2]:
                        break
                    lit.append(pix[k])
                    k += 1
                if not lit:  # nothing but a run of 3+ ahead; shouldn't happen
                    lit = [pix[i]]
                    k = i + 1
                row.append(len(lit))
                for p in lit:
                    row += p
                i = k
        if len(row) > 0x7FF or offset > 0x1FFFFF:
            raise ValueError(f"row {y}: too large for the format ({len(row)} B at {offset})")
        size = len(row) * 32
        header += bytes([offset & 0xFF, (offset >> 8) & 0xFF,
                         ((offset >> 16) & 0x1F) | (size & 0xFF), (size >> 8) & 0xFF])
        body += row
        offset += len(row)
    return bytes(header + body)


def pad4(b: bytearray):
    while len(b) % 4:
        b.append(0)
