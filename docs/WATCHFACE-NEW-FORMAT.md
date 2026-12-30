# Formato quadranti "new" MoYoung (api 0x23)

Fonte: quadrante ufficiale Red Pulse (id 35115) scaricato dal cloud Da Fit
(`GET https://api.moyoung.com/faces/v4/list?lang=it&tpls=76&fv=MOY-B4E2-2.0.2&p=1&per_page=20&max_size=1310720&tested=yes&api_ver=53&func_ver=3`
→ URL `file` su `qn-hscdn2.moyoung.com`). Riferimenti: `extrathundertool` (struct dei tipi),
`wrist-canvas` (codec blob RLE). `dawft` NON è adatto: lavora sul vecchio Type C (fileID 0x81).

## Struttura del file (.bin)

```
0x000  16B header: u16 api=0x0023, u16 0xFFFF, u32 preview_off, u16 pv_w, u16 pv_h,
                   u16 digits_off (=16), u16 elements_off
0x010  u16 0x0101, poi n record da 83B (digit set):
         u8 set_id, 10 x (u32 off, u16 w, u16 h), u16 (0x0101 usato, 0 non usato)
       poi lista elementi, terminata da 00 00; padding 0x00 a 4 byte
       poi blobs (pad 0xFF a 4 byte), preview blob 140x140, pad 0xFF
```

Blob: tabella righe (4B/riga: u16 off_lo, u16 (len<<5 | off_hi5)) + RLE per riga:
`cmd & 0x80` ripete il pixel (cmd&0x7F) volte; altrimenti `cmd` pixel letterali.
Pixel = 3 byte [alpha, RGB565 hi, lo]. Round-trip verificato: 84/84 blob identici.

Ordine blob ufficiale: dash(1x1), bg(240x240), set0..4, temp(3), set5, set6, 9 icone meteo,
preview.

## Elementi usati (offset relativi all'elemento)

| e_type | nome | size | campi |
|---|---|---|---|
| 0x23 | Dash | 10 | u32 off, w, h (1x1 trasparente) |
| 0x00 | Image | 14 | x, y, u32 off, w, h (background) |
| 0x09 | KCalNum | 17 | set, align, x, y, unknown[9] |
| 0x07 | StepsNum | 26 | set, align, x, y, unknown[18] |
| 0x0d | DayNum | 12 | set, align, xy[2] |
| 0x0f | MonthNum | 12 | set, align, xy[2] |
| 0x15 | BatteryNum? | 8 | set, align, x, y |
| 0x1c | TempNum | 32 | set, align, x, y + 3 owh ('-', °C, °F) |
| 0x02 | TimeNum | 34 | set[4], xy[4], padding[12] |
| 0x1b | Weather | 79 | sub, x, y + 9 owh (icone 15x15) |

## Upload e attivazione (verificato sul D2)

- fid 0x74 (116): start `FE EA 20 09 74 <size BE4>`; il watch chiede i blocchi
  (`74 <idx BE2>`), risposta su FEE6 in chunk; al completamento richiesta
  `FF FF <CRC16 BE2>`; conferma `6E 00 00 00 00` (ok) / `FF FF FF FF`.
- commit: `B4 11 <id16 BE> 00 00 01` → il quadrante viene applicato.
- `0x19 [1]` resta la selezione del quadrante personalizzato (slot 0).

## Risultato

Ufficiale tal quale → visibile. Nuovo quadrante (sfondo e cifre ricolorati, anteprima
rigenerata) costruito dalla stessa struttura → visibile. `face_n.build()` è byte-identico
all'ufficiale nel self-test. Script in `tools/moyoung-newformat/`.
