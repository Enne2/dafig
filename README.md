# Da Fig

App Android dedicata al solo smartwatch **D2** (Moyoung V2, firmware `MOY-B4E2-2.0.2`, JieLi),
alternativa locale a Da Fit. Fase 1: nessun cloud, dati solo sul telefono. Fase 2: Nextcloud.

Stile: LCD monocromatico di **Terminal Signal** (IBM Plex Mono + Silkscreen, cornici 1px,
icone pixel 12x12, tema `LcdMidnight`).

## Stato: slice 1-6 (BLE, cuore, sonno, impostazioni, notifiche, quadrante)

- scansione BLE con filtro su nome `D2` e service data `0x16` UUID `FEEA` (firmwareType, platform, chipId, function)
- connessione GATT, MTU 512, notifiche `FEE3`/`FEE1`/`2A37`
- lettura `2A29` produttore (`MOYOUNG-V2`), `2A28` revisione software, `2A24`/`2A27`/`2A25`, `2A19` batteria
- comandi `5A 00` / `5A 01` / `5A 08` (nome protocollo, firmware watch, versione app)
- schermata dispositivo con batteria a blocchi e log dei frame
- schermata **IMPOSTA → NOTIFICHE**: accesso listener, interruttore inoltro, ultime notifiche inoltrate
  (cmd `0x41`: tipi estesi 8 WhatsApp, 17 Gmail, 20 Outlook, 53 Teams, 14 Telegram, 12 Messenger, 11 altre app;
  `0x1C 01` per abilitare "altre app"; estrazione testo da MessagingStyle/BigText/Gmail; pulsante test 5 tipi)
- schermata **IMPOSTA**: schermo (timeout e fascia sveglia al polso), trova orologio (`0x61` telefono→watch, vibrazione/squillo),
  trova telefono (`0x62` bidirezionale, suoneria+vibrazione),
  sveglie (`B9`) e contatti (`F2`) gestiti in Room e sincronizzati col watch
- schermata **SONNO**: richiesta notti `33 03`/`33 04`, parser fasi (leggero/profondo/REM/veglia),
  linea temporale della notte, storico ultime 7 notti, salvataggio in Room (`sleep_segment`)
- schermata **CUORE**: misura live (comando `6D 00`, notifiche `2A37`), serie di oggi a 5 minuti (`35 00..03`),
  storico con timestamp (`AB 00`), salvataggio in Room (`heart_rate`) e grafico LCD della giornata
- **icona app**: fico con orologio (adaptive icon colorato + livello monochrome Android 13; icona monocromatica
  `ic_stat_dafig` per notifica/barra di stato e glifo nelle barre in alto delle schermate).
- **volume e vibrazione**: all'avvio invia al watch volume massimo/attuale (0x67 0D/0C = 15/15), così le
  notifiche si sentono. "Trova orologio" invia 0x61 (suoneria) + 8 impulsi di vibrazione 0x53 0C ogni 500 ms
  (verificato sul D2: suona e vibra). Il comando 0xB8 (intensità vibrazione) non è supportato dal D2.
  Mapping tipi notifica filtrato su quelli supportati dal D2 (0..15,17,31,128), fallback tipo 11
  "altre app" per Outlook/Teams/app sconosciute (icona generica).
- **schermo**: timeout 30 s (cmd 0x7D; valori 5..30 s, il D2 non supporta "sempre acceso") e sveglia al
  polso/quick view attiva tutto il giorno 00:00-23:59 (cmd 0x18 + 0x72). Pannello SCHERMO in SETUP con
  scelta 5/15/30 s, attiva/disattiva polso, fascia personalizzata da-a (HH:MM) e lettura stato;
  applicati automaticamente all'avvio. Il pannello "obiettivo passi" è stato rimosso.
- **feedback UI**: i tasti (LcdSoftKey) si invertono immediatamente mentre vengono premuti; i messaggi
  di stato sono toast sovrapposti in alto (LcdToast) e non spostano più il layout.
- **servizio in background** (`service/WatchService.kt`, foreground service `connectedDevice`): mantiene la
  connessione BLE e l'inoltro notifiche con l'app chiusa/in background, riconnessione automatica ogni ~7 s,
  notifica persistente "Da Fig · Watch connesso", avvio da `MainActivity`, dal listener e da `BootReceiver`
  (BOOT_COMPLETED / MY_PACKAGE_REPLACED); richiede POST_NOTIFICATIONS.
- schermata **FACCE**: quadrante personalizzato del watch (slot 0). Lettura layout (`0x39`), invio layout
  (`0x38`, md5 PNG in nibble), upload sfondo 240x240 + thumbnail 140x140 in RGB565 big-endian (154400 byte)
  con protocollo `n0.b`: `0x6E` lunghezza, `BA 01` lunghezza pacchetto (10240), richieste chunk `0x6E [idx BE2]`,
  scrittura su `FEE6` a slice da 512 byte, verifica CRC-16 `FEEA` e ripristino sfondo predefinito (md5 zero);
  attivazione del quadrante con cmd `0x19 [01]` dopo il completamento dell'upload (verificato sul D2).
- **sync ora e fuso**: all'avvio della connessione invia cmd `0x31` (epoch 4 byte BE, orario locale letto come GMT+8,
  + `0x08`) e cmd `0xBB` (`07 00` + offset fuso LE4), come Da Fit (`syncTime`/`sendCurrentTimezone`):
  il watch si riallinea all'ora del telefono a ogni connessione.
- **risparmio energetico BLE**: riconnessione in background con backoff esponenziale 7→60 s, `autoConnect=true`
  (connessione passiva gestita dal sistema), timeout connessione 10 s; sync automatica HR/sonno una volta al giorno.
- **notifiche per-app**: inoltro solo delle app abilitate (default opt-in: WhatsApp, Telegram, Messenger, Gmail,
  Messaging) con toggle per app in IMPOSTA→NOTIFICHE; throttle Da Fit 600 ms per package (5 s WhatsApp)
  e filtro categoria non-message per il tipo SMS.
- **quadranti (formato "new" api 0x23)**: decodificato il formato dei quadranti cloud Da Fit
  (`docs/WATCHFACE-NEW-FORMAT.md`: elemento per elemento, blobs RLE, upload store fid `0x74`, commit `B4 11`),
  costruito e caricato sul D2 il quadrante "Digital Arc green" (sfondo verde, ora Silkscreen con `:`,
  data su due righe, anello batteria, archi secondi/minuti/ore sul perimetro). Strumenti in `tools/moyoung-newformat/`.

## Stile (tema) — segue Terminal Signal di default

Da Fig supporta vari stili modificabili (palette: sfondo, inchiostro, accento, tenue):

- **default**: `follow` — legge il tema corrente di Terminal Signal dal ContentProvider
  `content://com.minimo.launcher.theme/current` (colonne: theme, label, dark, background,
  foreground, accent, dim, font, source) e si aggiorna ai cambi tramite ContentObserver.
  Se il provider non è disponibile (Terminal Signal vecchio/non installato) usa il fallback
  `LCD Midnight`.
- **preset**: LCD Classic, LCD Midnight, LCD Amber, LCD Terminal, LCD Ice, LCD Paper,
  Midnight, Dracula, Solarized Dark, Gruvbox (varianti chiare/scure come Terminal Signal).
- **personalizzato**: 4 colori `#RRGGBB` modificabili dalla schermata **STILE** (da SETUP → cambia stile).
- La scelta esplicita è salvata in SharedPreferences (`style_choice`): `follow`, `preset:<id>` o
  `custom:<bg>,<ink>,<accent>,<dim>`. Cancellandola/`follow` si torna a seguire il launcher.

## Build

```
export JAVA_HOME=$HOME/opt/jdk-21.0.13.1+2
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Struttura

| file | contenuto |
|---|---|
| `ble/MoyoungProtocol.kt` | UUID, frame `FE EA <sizeHi> <sizeLo> <cmd> <payload>`, parser a reassemblaggio, advertisement |
| `ble/WatchBleClient.kt` | scanner, connessione GATT, coda operazioni, lettura caratteristiche, log |
| `DeviceViewModel.kt` | stato UI, ultimo indirizzo salvato in SharedPreferences |
| `ui/DeviceScreen.kt` | schermata dispositivo in stile LCD |
| `ui/theme/LcdStyle.kt` | componenti LCD portati da Terminal Signal (MIT), palette dinamica |
| `style/AppStyle.kt`, `style/LauncherThemeClient.kt` | catalogo stili, colori personalizzati, lettura ContentProvider Terminal Signal |
| `ui/StyleScreen.kt` | schermata STILE (segui launcher, preset, personalizzato) |
| `service/WatchService.kt`, `service/BootReceiver.kt` | foreground service BLE + riconnessione, avvio al boot |
| `data/HeartRate.kt`, `data/HeartRepository.kt` | entità Room `heart_rate`, DAO, repository |
| `data/Sleep.kt` | entità Room `sleep_segment`, parser `P.a`, repository sonno |
| `data/Settings.kt` | entità Room `alarm` e `contact` |
| `notify/` | `DaFigNotificationListener` + `NotificationForwarder` (mappa package→tipo) |
| `ble/MoyoungSettings.kt` | payload/parser sveglie, contatti, schermo/quick view |
| `ui/SettingsScreen.kt` | schermata IMPOSTA |
| `ui/HeartScreen.kt`, `ui/SleepScreen.kt`, `ui/ScreenTabs.kt` | schermate cuore/sonno e schede WATCH/CUORE/SONNO |
| `ble/MoyoungWatchface.kt` | layout/upload quadrante, RGB565 BE, md5, CRC-16 |
| `ui/WatchfaceScreen.kt` | schermata FACCE (photo picker, anteprima, progresso) |
| `docs/PROTOCOL.md` | mappa del protocollo per le funzioni della fase 1 |
| `docs/WATCHFACE-NEW-FORMAT.md` | formato quadranti "new" api 0x23 (elementi, blob, upload, lezioni) |
| `tools/moyoung-newformat/` | codec blob RLE (`moyface.py`), builder quadrante (`face_n.py`), varianti colore (`make_face*.py`) |
| `debug/DebugCmdReceiver.kt` | broadcast di debug (`net.enne2.dafig.DEBUG`) per comandi via adb (build debug) |
