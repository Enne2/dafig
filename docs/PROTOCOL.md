# Protocollo Moyoung V2 — mappa per Da Fig

Fonti: decompilato Da Fit 2.9.28 (`~/dafit-re/jadx-out`), log di sessione reale del 17/12/2026
(`~/dafit-re/logs/2026-12-17/log_10-58-59.txt`), verifica sul watch D2 (MAC `DF:66:5D:BF:5C:81`,
firmware `MOY-B4E2-2.0.2`, manufacturer `MOYOUNG-V2`, platform JieLi 6, chipId 1, function 0x9000).

## Trasporto BLE

| elemento | UUID | uso |
|---|---|---|
| servizio FEEA | `0000feea-…` | applicazione |
| FEE1 | `0000fee1-…` | stato/attività (read + notify) |
| FEE2 | `0000fee2-…` | comandi (write **senza risposta**) |
| FEE3 | `0000fee3-…` | risposte (notify) |
| 180A | Device Info | 2A29 manufacturer, 2A28 software revision, 2A25 serial (2A24/2A27 assenti sul D2) |
| 180F | Battery | 2A19 |
| 180D | Heart Rate | 2A37 |

MTU richiesto 512 → negoziato **517**. Bonding: DUAL (BR/EDR per HFP/chiamate).

## Frame

Telefono → watch: `FE EA <sizeHi> <sizeLo> <cmd> <payload…>`, `size = payload + 5`.
- `sizeHi = ((size >> 8) + 0x20) & 0xFF` (con MTU 20 il Da Fit usa `0x10` e un solo byte di lunghezza)
- `sizeLo = size & 0xFF`

Watch → telefono: stesso formato. Decodifica lunghezza:
`if (hi == 0x10) size = lo else size = ((hi & 1) << 8) | lo`.

Riferimenti decompilato: builder `M4/C2696q.a`, parser `p093f5/b.java`, costanti `G4/a.java`.

## Advertising (scan)

Record AD di tipo `0x16` (Service Data 16-bit), UUID `FEEA` little endian (`EA FE`):
`EA FE | firmwareType[3] | platform | chipId | function[2 LE]`
- `firmwareType` ASCII (es. `B4E`)
- `platform`: 1 Nordic, 2 Huntersun, 3 Realtek, 4 Goodix, 5 Sifli, 6 JieLi, 7 Bluetrum, 8 HiSilicon
- `function` bitfield (2048 bond, 128 code-bind, 4096 lyric, 32768 talk-band; D2 = `0x9000`)
Riferimento: `com/crrepa/ble/scan/CRPScanRecordParser.java`.

## Handshake slice 1 (verificato sul D2)

1. connessione GATT LE, `requestMtu(512)` → 517
2. notify su FEE3, FEE1, 2A37
3. lettura `2A29` → `MOYOUNG-V2`, `2A28` → `MOY-B4E2-2.0.2`, `2A25` → `5FC7527B`, `2A19` → batteria %
4. query dispositivo (cmd `5A`):
   - `5A 00` → risposta `5A 00` + stringa (`MOYOUNG-V2`)
   - `5A 01` → `5A 01` + stringa (`MOY-B4E2-2.0.2`)
   - `5A 08` → `5A 08 00 00 14 00` + stringa (`API_V1.0.0`; il testo parte da offset 5 del payload)

## Comandi per le prossime slice (dal decompilato)

| funzione | comando / metodo SDK | note |
|---|---|---|
| batteria | `2A19` + notify | `queryDeviceBattery` |
| HR oggi | `0x35 00` / `0x36 00` (`queryTodayHeartRate(1/2)`) | risposta con campioni |
| storico HR | `0xAB 00` (`queryHistoryHeartRate`) | `-85` in Java signed |
| sonno | `queryHistorySleep(day)` → comando dedicato + parser sonno | richiede giorno |
| obiettivo passi | `sendGoalSteps` | impostazione |
| contatti | `sendContact(CRPContactInfo)` | 8 slot, nome max 20 char |
| sveglie | `addAlarm` / `deleteAlarm` | |
| trova telefono | comando find-phone | |
| notifiche | blocco notifica (tipo app + titolo + testo) | NotificationListenerService |
| watchface | `sendWatchFace` JieLi (bin, preview 140×140, layout 240×240) | conversione bitmap + upload a chunk |

I dettagli di ciascun comando vanno estratti da `com/crrepa/i/a.java` + parser `p093f5/b.java`
e verificati con log di traffico prima di scrivere il codice.

## Frequenza cardiaca (slice 2, verificata sul D2)

| funzione | richiesta | risposta |
|---|---|---|
| serie oggi (5 min) | `35 00`, poi `35 01..03` | cmd `0x35`, payload = `indice(1B) + 72 campioni`; 4 chunk = 288 campioni (24h × 5 min), 0 o fuori 40..200 = nessun dato |
| storico con timestamp | `AB 00` | cmd `0xAB`, payload = `sub(00) + count? + record da 5 byte`: `bpm(1B)` + `timestamp u32 LE in secondi`; nessun record = payload `00 00` |
| misura singola / live | `6D 00` (start), `6D FF` (stop) | durante la misura il watch invia **notifiche standard `2A37`** ~1/s (flags `0x06` = 8-bit + contact detected, es. `06 5F` → 95 bpm); ack di stop: cmd `0x6D` payload `FF` |
| intervallo battito automatico (set) | `1F <valore>` | Da Fit `M4/n0.a(int)` → cmd `31` = `0x1F`, 1 byte: `0`=off, `1/2/4/6` = 5/10/20/30 min (`BandTimingHeartRateProvider.HEART_RATE_INTERVAL_ARRAY`, etichetta = valore × 5 min); `disableTimingMeasureHeartRate` = `0x1F 00` |
| intervallo battito automatico (query) | `2F` senza payload | risposta cmd `0x2F`, payload 1 byte = valore (letto da `Y4/X.g`), callback `onTimingMeasure` |

Note:
- `0x36 00` (yesterday) e `B6 02 <day> <idx>` (timing HR history) vengono inviati da Da Fit ma sul D2 **non hanno risposto** nel log del 17/12: non implementati.
- La serie `0x35` sul D2 nuovo era tutta a 0 (nessuna misura registrata): i campioni non validi vengono scartati prima del salvataggio.
- Parser di riferimento: `Y4/X.java` (`i()`, `d()`, `f()`, `b()`), builder comandi `M4/n0.java`.

## Persistenza locale (Room, fase 1)

`dafig.db`, tabella `heart_rate(id, timestamp, bpm, source)`, indice unico `(timestamp, source)`.
Sorgenti: `SERIES` (serie 5 min di oggi, base = mezzanotte locale + indice × 5 min), `ONCE` (misura manuale),
`HISTORY` (record `0xAB`).

## Sonno (slice 3, verificata sul D2)

Richiesta: cmd `0x33` con payload `03` = notte di ieri (`dayIndex=1`), `04` = l'altro ieri (`dayIndex=2`)
(`M4/c0.a` in Da Fit manda 3 per today/yesterday e 4 per day-before; sul D2 risponde solo a 3 e 4).
Risposta: cmd `0x33`, payload = `tipo(1B)` + record da **3 byte** `[stato, ora, minuto]`:
- `tipo` 3/4 → `dayIndex = tipo - 2`; `tipo` 1/2 = passi (ignorati)
- `stato`: 0 sveglio, 1 leggero, 2 profondo, 3 REM
- ogni record apre una fase che dura fino al record successivo (se l'ora cala si aggiungono 24h)
- risposta "vuota" del D2 nuovo: `33 03 00 00 00` (un solo record 0 0 0 → zero segmenti)

Data della notte (regola Da Fit, `Y4/P.a(byte[], boolean)` + `p093f5/b.a(CRPSleepInfo, day)`):
`data = oggi - dayIndex + (1 se ora locale >= 20:00)`.

Comandi provati ma **senza risposta** sul D2: `32` (sync sleep oggi) + `B6 01 <day>` (richiesta sonno),
`BC 01 00` (sonno pomeridiano/nap). Implementato solo `0x33`; il parser `0xBC` (record da 6 byte:
`01 hh mm 00 hh mm`, `P.b(byte[])`) è pronto per quando il watch risponderà.

Persistenza: tabella Room `sleep_segment(id, dayEpoch, startMin, endMin, state, durationMin, source)`,
indice unico `(dayEpoch, startMin, state)`; migrazione 1→2 in `DaFigDatabase`.

## Sveglie, obiettivo passi, contatti, trova telefono (slice 4, verificati sul D2)

### Sveglie — servizio B9
| azione | payload cmd `0xB9` | risposta |
|---|---|---|
| leggi sveglie | `15 04` | `B9` payload `15 04 <count>` + record da 8 byte |
| aggiungi/modifica | `05 00` + record(8) | nessuna risposta dedicata (verifica con lettura) |
| cancella una | `05 02 <id>` | nessuna risposta |
| cancella tutte | `05 03` | nessuna risposta |

Record(8): `[id, enabled(1/0), tipo(0=una volta, 1=ogni giorno, 2=giorni scelti), ora, minuti, dataHi, dataLo, repeatMask]`.
`repeatMask` bit 0..6 = Lun..Dom (127 = ogni giorno, 0 = una volta). Per "una volta" `dataCode = ((anno-2015)<<12) | (mese<<8) | giorno`.
Verifica reale: aggiunta 07:00 daily (`B9 05 00 00 01 01 07 00 00 00 7F`) → lettura `B9 15 04 01 00 01 01 07 00 00 00 7F`; due sveglie e `05 03` → 0.

### Obiettivo passi — cmd `0x16` (non più esposto nella UI Da Fig)
payload 4 byte big-endian (es. 8000 = `00 00 1F 40`). Nessun ack.

### Contatti — cmd `0xF2`
| azione | payload | risposta |
|---|---|---|
| config | `00` | `F2 00 <count> <w> <h> <nomeMax>` (D2: count 8, avatar 0×0, nome 20) |
| conteggio | `EE` | `F2 EE <count>` |
| salva | `02 <id> 01 <w> <h> <addr 4B BE> <nome 20B UTF-8> <numero 20B UTF-8>` (49 B) | `F2 FE <id> <esito>` (0 = ok) |
| cancella | `01 <id>` | `F2 FE <id> <esito>` |

Nota: sul D2 di test c'erano 2 contatti residui di Da Fit; il test ha aggiunto e poi cancellato l'id 0, lasciando l'id 1.

### Trova orologio (telefono → watch) — cmd `0x61`
Payload vuoto (`FE EA 20 05 61`), nessuna risposta dal watch (Da Fit `findBand()`): il watch vibra/squilla
per farsi trovare. Verificato sul D2 il 17/12/2026 (frame inviato, connessione stabile; conferma visiva/audio lato utente).

### Trova telefono — cmd `0x62` (bidirezionale)
- watch → telefono: payload vuoto o `00` = AVVIA; payload ≠ 0 = STOP.
- telefono → watch: `62 01` = "sto squillando" (inviato all'avvio), `62 FF` = stop.
L'app riproduce la suoneria di sistema, vibra e mostra il tasto STOP.

## Notifiche al watch (slice 5, verificata sul D2)

Comando `0x41`: payload = `[tipo(1B)] + testo UTF-8`.
- tipi (MoyoungConstants): 0 chiamata, 1 SMS, 2 WeChat, 3 QQ, 4 Facebook/Messenger, 5 Twitter,
  6 Instagram, 7 Skype, 8 WhatsApp, 9 Line, 10 Kakao, **11 altre app**, -1 (0xFF) fine chiamata.
- formattazione Da Fit (`V4/a.java`): rimozione emoji; il titolo prima di `:` viene limitato a 64 byte;
  il testo totale viene troncato in byte (230 di default, 92 schermo piccolo, 180 Hs) con `…` (U+2026).
- testo tipico: `"<titolo>: <contenuto>"`; nessuna risposta/ack osservata dal watch.
- verifica reale: `FE EA 20 29 41 08 4D 61 72 69 6F 3A ...` (tipo 8, "Mario: ciao questo è un test lungo"),
  `... 41 0B 47 69 75 6C 69 61 ...` (tipo 11, "Giulia: Ciao dal listener completo").

Estensione tipi (Da Fit `resolveMessageType` + `V4.b` per firmware >=161, verificata sul D2 il 17/12/2026):
`17` Gmail, `20` Outlook, `53` Microsoft Teams, `14` Telegram, `12` Messenger, `46` WhatsApp Business;
WhatsApp resta `8`, Facebook `4`, Instagram `6`, Twitter `5`, Skype `7`, Line `9`, Kakao `10`, WeChat `2`.
Cmd `0x1C` payload `01` abilita le notifiche "altre app" sul watch (Da Fit `sendOtherMessageState`):
inviato all'avvio da Da Fig.
Tipi realmente supportati dal D2 (`onMessageList` Da Fit): `[0..15, 17, 31, 128]`. Outlook (20) e Teams (53)
non sono supportati → Da Fig li mappa sul tipo 11 generico. Il protocollo custom-push icone (cmd BB 22 01)
non risponde sul D2, quindi non è possibile caricare icone app personalizzate.
Audio: all'avvio Da Fig invia volume massimo/attuale al watch (cmd 0x67 payload 0D/0C, 15/15). DND
interrogato (cmd 0x81): 0/0 = disattivato. Notifica 0x41: vibra e suona (verificato sul D2).
Cmd 0xB8 (intensità vibrazione): nessuna risposta sul D2, non supportato.
Vibrazione diretta: cmd 0x53 payload 0x0C (Da Fit sendBoundVibration) produce un impulso di vibrazione,
verificato sul D2. "Trova orologio" (0x61) da solo fa solo il suono: Da Fig invia 0x61 + 8 impulsi
0x53 0C ogni 500 ms, così il D2 suona e vibra.
Verifica visiva sul D2: i cinque test tipo 8 (WhatsApp), 17 (Gmail), 20 (Outlook), 53 (Teams), 11 (altre app)
sono comparsi tutti sul watch.

Lato app: `NotificationListenerService` (`DaFigNotificationListener`) inoltra le notifiche posted
(salta il proprio package, i group summary e i vuoti) a `NotificationForwarder`, che mappa il package
sul tipo e chiama `WatchBleClient.sendNotification`. Interruttore `inoltra on/off` in IMPOSTA.
Il listener estrae titolo/testo da `EXTRA_TITLE`/`EXTRA_CONVERSATION_TITLE`, `EXTRA_TEXT`/`EXTRA_BIG_TEXT`,
`EXTRA_TEXT_LINES` (prima riga per Gmail) e `EXTRA_MESSAGES` (MessagingStyle); deduplica lo stesso contenuto
entro 10 s. In IMPOSTA → NOTIFICHE c'è il pulsante "invia test notifiche" (5 tipi: WhatsApp, Gmail, Outlook,
Teams, altre app). Le notifiche reali arrivano anche con Da Fig in background/chiusa grazie a `service/WatchService`
(foreground service `connectedDevice`, riconnessione ogni ~7 s, START_STICKY, avvio da MainActivity,
listener e BootReceiver; notifica persistente). Verificato sul Motorola: con Terminal Signal in primo
piano il processo Da Fig (pid 11931) restava vivo con `WatchService isForeground=true` e una notifica
posta dal sistema è stata inoltrata (tipo 11, frame `FE EA 20 12 41 0B ...`).

Abilitazione: Impostazioni → Accesso notifiche, oppure
`adb shell cmd notification allow_listener net.enne2.dafig/net.enne2.dafig.notify.DaFigNotificationListener`.


## Quadrante personalizzato (slice 6, verificata sul D2)

Il D2 espone un quadrante personalizzabile (slot 0 della lista Da Fit, `customize=true editable=true`):
il watch disegna i propri elementi ora/data sopra uno sfondo 240x240 scelto dall'utente.

### Layout

- **Lettura**: cmd `0x39` senza payload → risposta cmd `0x39` (46 byte).
  Campi (`Y4.C2756b`): `[0]` timePosition, `[1]` timeTopContent, `[2]` timeBottomContent,
  `[3..4]` colore testo RGB565 big-endian (`0xFFFF` bianco), `[5..36]` md5 sfondo (32 byte, un nibble per byte),
  `[37..38]` width, `[39..40]` thumbWidth, `[41..42]` height, `[43..44]` thumbHeight,
  `[45]` compression (`0xFF` = ORIGINAL).
  Risposta reale D2: `00 00 01 FF FF <32 zeri> 00 F0 00 8C 00 F0 00 8C FF` → 240x240, thumb 140x140, ORIGINAL.
- **Scrittura**: cmd `0x38` payload 37 byte (`M4.C2689j`):
  `[timePosition, timeTopContent, timeBottomContent, rgb565Hi, rgb565Lo, md5(32)]`.
  `md5` = md5 (32 hex lower) del PNG 240x240 dello sfondo, codificato **un nibble per byte**
  (`ByteUtils.toByte(char)`), non ASCII. Dopo upload il D2 eco il nuovo md5 nella query `0x39`.
  Sfondo predefinito di fabbrica = md5 tutto zero (inviare il layout con md5 zero lo ripristina).
- **Attivazione**: dopo il completamento dell'upload (CRC ok, ack `6E 00 00 00 00`) il watch salva
  lo sfondo ma NON lo mostra. Serve un comando di attivazione: sul D2 il cmd `0x19 [01]` commuta
  al quadrante personalizzato — verificato live il 30/12/2026 (senza, l'upload completa ma lo schermo
  resta invariato). Da Fit invia l'attivazione dopo il transfer (`sendDisplayWatchFace`, cmd `0x19`).

### Upload sfondo (protocollo `com.crrepa.n0.b`, compressione ORIGINAL)

Dati (`R4.b.a(bitmap,false).f()`): pixel RGB565 **big-endian**, riga per riga dall'alto:
1. immagine principale 240x240 → 115200 byte
2. thumbnail 140x140 → 39200 byte
Totale **154400 byte**. Il main viene mascherato in cerchio (nero fuori); la thumbnail è solo ridimensionata.
Il thumbnail viene concatenato dopo il main (in `n0.b.a(boolean,Bitmap[])` l'offset si aggiorna al primo blocco).

Sequenza (verificata live, ~4 s):
1. app → `FEE2`: cmd `0x38` layout con il nuovo md5; poi cmd `0x6E` payload lunghezza totale BE4 (`00 02 5B 20`).
2. watch → `FEE3`: cmd `0xBA 01 <lenLo> <lenHi>` (lunghezza pacchetto, D2 = `00 28` → 10240; arriva da solo dopo `0x6E`).
3. watch → `FEE3`: cmd `0x6E` payload `[idxHi, idxLo]` = richiesta chunk `idx` (big-endian 2 byte, 0..15 per 154400 byte).
4. app → `FEE6`: chunk di 10240 byte (l'ultimo 800), inviato a slice da 512 byte con WriteType 1
   (NO_RESPONSE), attendendo `onCharacteristicWrite` tra gli slice.
5. fine dati: watch → `FEE3` cmd `0x6E` payload `FF FF <crcHi> <crcLo>`; CRC-16 su tutto il file con init `0xFEEA`
   (`com.crrepa.n0.e.a`, byte-swap ad ogni passo; D2 atteso = calcolato = 0xFAE0 per il test).
6. app → `FEE6/FEE2`: cmd `0x6E` payload `00 00 00 00` (CRC ok) oppure `FF FF FF FF` (errore).

### Nota: upload quadranti dello store JieLi (cmd `0x74`) — non usato dalla UI

Dal log Da Fit 13:27-13:28 il download di un quadrante store (file `.bin` Moyoung/JieLi, es. `29593.bin`,
192396 byte) usa `I4.b`: prima `BA 01` (→ 10240), poi cmd `0x74` payload lunghezza BE4; il watch chiede i chunk
con cmd `0x74` payload `[idxHi, idxLo]` (stesso schema di `0x6E`), dati grezzi del file su `FEE6`, chiusura
`74 FF FF <crcHi> <crcLo>` → risposta `74 00 00 00 00`. Attivazione: cmd `0xB4` payload
`[0x11, id LE4, (flag se multipli)]` e cmd `0x19` payload `[indice lista 1-based]` (es. `07`).

## Sincronizzazione ora e fuso (verificato sul D2)

Da Fit `syncTime()` + `sendCurrentTimezone()` (`M4/C0.b`, `M4/C0.c`), inviati in `handleConnected`:

- **cmd `0x31`** payload 5 byte: `u32 BE epoch_sec` + `0x08`. L'epoch è l'orario locale del telefono
  *letto come GMT+8* (Da Fit formatta `yyyy-MM-dd HH:mm:ss` in locale e fa il parse con TZ `GMT+8`).
  Esempio: locale 2026-12-31 01:29 CET → 1798651745 → `31 6B 35 3F 61 08`.
- **cmd `0xBB`** (byte -69 = 0xBB) payload 6 byte: `07 00` + `i32 LE offset_secondi` del fuso
  (`TimeZone.getDefault().getOffset(now)/1000`; Europe/Rome CET = 3600 → `07 00 10 0E 00 00`).

Senza questi due comandi il watch tiene l'ora del proprio RTC e si disallinea: Da Fig li invia
in `enqueueStartupOps` dopo `B4 10`.

## Riconnessione e risparmio energetico (implementato in Da Fig)

- `WatchService` chiama `ensureConnected()` ogni 7 s; quando disconnesso tenta la connessione con
  **backoff esponenziale 7 → 14 → 28 → 60 s** (`reconnectBackoffMs`, contatore `connectFailures`,
  azzerato a connessione riuscita).
- I tentativi in background usano **`autoConnect=true`** (connessione passiva gestita dal controller);
  la connessione diretta resta solo dal flusso UI.
- Timeout di connessione 10 s; chiusura GATT su errore.
- Sync automatico dati implementato in `WatchBleClient` (non nel ViewModel): a ogni connessione `PRONTO`
  invia `0x35 00`, poi `0xAB 00` e il sonno (`33 03`/`33 04`), con throttle 120 s come Da Fit
  (`syncTodayHeartRate`). Il salvataggio in Room è nel client (scope IO proprio), così funziona anche con
  l'app chiusa; il throttle viene aggiornato solo a serie completata (`finalizeSeries`).
- Serie `0x35`: chunk mancante → retry mirato (max 2, timeout 4 s per chunk); allo scadere si salva quanto
  arrivato (chunk mancanti = zeri, scartati da `saveSeries`). Storico `0xAB`: sub ≠ 0 viene solo loggato.
