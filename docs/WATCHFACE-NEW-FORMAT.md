# Formato quadranti "new" MoYoung (api 0x23)

Fonte: quadranti ufficiali scaricati dal cloud Da Fit
(`GET https://api.moyoung.com/faces/v4/list?lang=it&tpls=76&fv=MOY-B4E2-2.0.2&p=1&per_page=20&max_size=1310720&tested=yes&api_ver=53&func_ver=3`
→ URL `file` su `qn-hscdn2.moyoung.com`; 387 quadranti, tpls=76). Riferimenti esterni:
`extrathundertool` (david47k, struct dei tipi), `wrist-canvas` (vs182, codec blob RLE).
`dawft` NON è adatto: lavora sul vecchio Type C (fileID 0x81).

`api_ver` nel catalogo (= primo u16 del file) è la **revisione del formato**: 288 file sono 35
(0x23), gli altri sono revisioni 2..46 della stessa famiglia (header/digit set/elementi identici).
Il D2 accetta fino all'api 53 (BA 02 → api=53 feature=3).

## Struttura del file (.bin)

```
0x000  16B header: u16 api_ver, u16 0xFFFF, u32 preview_off, u16 pv_w, u16 pv_h,
                   u16 digits_off (16; 0 = nessun digit set), u16 elements_off
0x010  (se digits_off=16) u16 0x0101, poi n record da 83B (digit set):
         u8 set_id, 10 x (u32 off, u16 w, u16 h), u16 flag (0x0101 usato, 0x0000 NON = inutilizzato)
       poi lista elementi, terminata da 00 00; padding 0x00 a 4 byte
       poi blobs (pad 0xFF a 4 byte), preview blob 140x140, pad 0xFF
```
Api 26/46: prefisso digit esteso `00 02 00 00` (+ `00 02 01 00`) prima di `01 01`.

Blob: tabella righe (4B/riga: u16 off_lo, u16 (len<<5 | off_hi5)) + RLE per riga:
`cmd & 0x80` ripete il pixel (cmd&0x7F) volte; altrimenti `cmd` pixel letterali.
Pixel = 3 byte [alpha, RGB565 hi, lo]. Codec: `tools/moyoung-newformat/moyface.py`.

## Elementi (dimensione, campi)

| e_type | nome | size | campi |
|---|---|---|---|
| 0x00 | Image | 14 | x, y, u32 off, w, h (sfondo, cap, colon…) |
| 0x02 | TimeNum | 34 | set[4] (H1,H2,M1,M2), xy[4], padding[12] |
| 0x04 | DayName | 63 | n_type, x, y, 7 owh (LUN..DOM / SUN..SAT) |
| 0x05 | BatteryFill | var 31-45 | prefisso 20B (x,y,owh,02 02, dim, 03 01) + coda stile+xy+owh |
| 0x06 | HeartRateNum | 26 | set, align, x, y, 18 zeri — sul D2 il valore compare solo dopo una misura (manuale `0x6D` o automatica): a quadrante appena caricato resta vuoto fino alla misura successiva |
| 0x07 | StepsNum | 26 | set, align, x, y, 18 zeri |
| 0x08 | (punto decimale) | 42 | sub, flag, x, y, 24 zeri, 1 owh, 2 zeri |
| 0x09 | KCalNum | 17 | set, align, x, y, 9 zeri |
| 0x0a | TimeHand | 19 | sub (0=ore,1=min,2=sec), x1, y1, u32 off, w, h, pivot x, pivot y |
| 0x0d | DayNum | 12 | set, align, xy[2] (stessa y) |
| 0x0e | MonthName | 198 | x, y, 24 owh (12 usati: GEN..DIC) |
| 0x0f | MonthNum | 12 | set, align, xy[2] |
| 0x10 | YearNum | var 3+5n | u8 n, n set, n*(x,y) → ANNO (n=4 YYYY, n=2 YY) |
| 0x11 | AM/PM | 27 | sub, 2 xy, 2 owh (2 varianti) |
| 0x12 | BarDisplay | 8+8*count | sub (6=batteria), count, x, y, count owh (11 frame) |
| 0x14 | badge | 23 | sub, x, y, 2 owh |
| 0x15 | BatteryNum | 8 | set, align, x, y (percentuale) |
| 0x18 | TimeNum alt | 12 o 46 | 12B = set,align,2xy; 46B = tempo con secondi (dopo i 2 xy c'è 01 02) |
| 0x1a | FrameAnim | 8+8*n | u8,u8, x, y, n owh 240x240 (3+ frame alternativi) |
| 0x1b | Weather | 79 | sub, x, y, 9 owh (icone meteo) |
| 0x1c | TempNum | 32 | set, align, x, y, 3 owh (-, °C, °F) |
| 0x1d | Unknown29 | 3 | |
| 0x1e | badge/area | 12 | x, y, w, h, u16 0 |
| 0x1f | unità | 22 | x, y, 2 owh (km/h, mph) |
| 0x23 | Dash | 10 | u32 off, w, h (1x1 trasparente; a volte offset invalido, inerte) |
| 0x2e | FrameAnim2E | var 15+4n | n=2 → 23 B (solo api 46) |

Note: `align`: 0=sinistra, 1=destra, 2=centro, 3=esplicito. DayNum/MonthNum: stessa y per le due cifre (253/253).

## Upload e attivazione (verificato sul D2)

- fid 0x74 (116): start `FE EA 20 09 74 <size BE4>`; il watch chiede i blocchi (`74 <idx BE2>`),
  dati su FEE6 in chunk 512 B (write-no-response); al completamento `FF FF <CRC16 BE2>`;
  conferma `6E 00 00 00 00` (ok) / `FF FF FF FF`.
- commit: `B4 11 <id16 BE> 00 00 01` → il quadrante viene applicato.
- `0x19 [1]` resta la selezione del quadrante personalizzato (slot 0).

## Lezioni dai test sul D2 (bootloop)

- Togliere elementi dalla lista (0x09/0x07/0x1b) → bootloop.
- Aggiungere TimeHand 0x0a a una base tipo Red Pulse (0x02 ecc.) → bootloop anche con immagini e
  geometria ufficiali di Elegant Tempo (provato sub 2, sub 0/1/2, con cap 0x00 finale).
- Funziona: spostare fuori schermo (x=300,y=300) gli elementi da nascondere (restano nella lista);
  partire da Elegant Tempo (0x23, 0x00, 0x0a×3, 0x00) e aggiungere/posizionare gli elementi PRIMA
  delle lancette. Evitare align=2 su 0x15/0x1c/0x06 (ufficiale: align=0).
- Recupero: il watch in bootloop si connette ~8 s; in quella finestra inviare Red Pulse ufficiale
  (commit 35115) ripristina.

## Quadrante costruito: "Digital Arc green"

- base Elegant Tempo (api 35); sfondo verde disegnato (cerchio #061006 + anello perimetro r=108 #1D3A24);
- ora 24×32 Silkscreen (set 5/6) su una riga, due punti `:` come Image 0x00 (TimeNum);
- data su due righe: `GIO 30` (0x04+0x0d) / `DIC 2026` (0x0e+0x10), Silkscreen 10px, cifre 8×10 (set 0);
- batteria: 0x15 a (112,164) + anello concentrico 0x12 (sub=6, 11 frame 240×240, r=94, #7EE787);
- battito 0x06 a (112,182), set 3 (stesse cifre della batteria, 7×14, DIM), align 0: sotto la percentuale;
- tre archi verdi sul perimetro (TimeHand r=108, spessore 6), ordine secondi (12°, #3FB950) →
  minuti (6°, #7EE787) → ore (4°, #C8FFC8);
- cap 0x00, kcal, passi e meteo spostati fuori schermo.

Script: `tools/moyoung-newformat/` (`face_n.py` builder Red Pulse byte-identico, `moyface.py` codec,
`make_face.py`/`make_face2.py` varianti colore).
