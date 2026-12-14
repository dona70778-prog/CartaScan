# Piano di Test CartaScan

**Versione**: 1.2.0-beta | **Target**: Android 9+ (API 28-35) | **Package**: `it.cartascan.app`

---

## Legenda

| Simbolo | Significato |
|---------|-------------|
| 📱 **Device fisico** | Richiede hardware reale (camera, biometria, Google Play Services) |
| 🖥️ **Emulatore** | Eseguibile su Android Emulator (API 28+) |
| 🔴 **Critico** | Bloccante per release |
| 🟡 **Alto** | Importante, testare prima di beta |
| 🟢 **Medio** | Funzionalità standard |
| 🔵 **Basso** | Edge case / nice-to-have |

---

## 1. Flusso Scansione → Archivio → Modifica → Export

### 1.1 Scansione ML Kit Document Scanner

| ID | Scenario | Priorità | Device | Note |
|----|----------|----------|--------|------|
| SCAN-01 | Avvio scanner, rilevamento bordi automatico su documento A4 | 🔴 | 📱 | Verificare ritaglio prospettico corretto |
| SCAN-02 | Scansione multi-pagina (20 pagine max) | 🔴 | 📱 | Contatore pagine, salvataggio progressivo |
| SCAN-03 | Filtri: originale, bianco/nero, colore, foto | 🟡 | 📱 | Confronto visivo output |
| SCAN-04 | Rotazione automatica (0°, 90°, 180°, 270°) | 🟡 | 📱 | Documento ruotato fisicamente |
| SCAN-05 | Annulla scansione → ritorno home senza salvare | 🟢 | 📱 | Nessun file residuo in archivio |
| SCAN-06 | Scansione in condizioni luce scarsa | 🟢 | 📱 | Qualità accettabile / messaggio guida |
| SCAN-07 | Importa foto da galleria (selettore Android) | 🟡 | 🖥️/📱 | Verifica selezione multipla |

### 1.2 Archivio (Organizzazione)

| ID | Scenario | Priorità | Device | Note |
|----|----------|----------|--------|------|
| ARC-01 | Creazione cartella, rinomina, elimina | 🔴 | 🖥️ | Persistenza dopo riavvio app |
| ARC-02 | Sposta documento tra cartelle | 🔴 | 🖥️ | UUID cartella corretto |
| ARC-03 | Riordina pagine dentro documento (drag/drop) | 🟡 | 🖥️ | Ordine salvato in export |
| ARC-04 | Estrai pagine → nuovo documento | 🟡 | 🖥️ | Originale intatto, copia creata |
| ARC-05 | Unisci due documenti → nuova copia | 🟡 | 🖥️ | Pagine in sequenza corretta |
| ARC-06 | Ricerca testuale per nome documento | 🟢 | 🖥️ | Case-insensitive, partial match |
| ARC-07 | Ordinamento: nome, data, cartella | 🟢 | 🖥️ | Toggle ascendente/discendente |

### 1.3 Modifica Pagina (PageEditor)

| ID | Scenario | Priorità | Device | Note |
|----|----------|----------|--------|------|
| EDI-01 | Aggiungi testo (posizione, font, colore, dimensione) | 🔴 | 🖥️ | Crea copia, originale invariato |
| EDI-02 | Firma disegnata a mano libera | 🔴 | 📱 | Touch input, non firma digitale |
| EDI-03 | Filigrana testo/immagine (opacità, rotazione) | 🟡 | 🖥️ | Layer sovrapposto corretto |
| EDI-04 | Oscuramento area rettangolare (nero opaco) | 🔴 | 🖥️ | Dati sensibili non recuperabili |
| EDI-05 | Annulla/ripristina (undo/redo) | 🟡 | 🖥️ | Stack storia limitato |
| EDI-06 | Salvataggio modifica → nuovo file in archivio | 🔴 | 🖥️ | Prefisso "modified_" o simile |

### 1.4 Export Formati

| ID | Scenario | Priorità | Device | Verifica |
|----|----------|----------|--------|----------|
| EXP-01 | **PDF ricercabile** (OCR latino + layer testo invisibile) | 🔴 | 🖥️ | `verify_searchable.py`: testo selezionabile, ricerca OK |
| EXP-02 | **PDF immagine** (pagine come JPG embeddate) | 🔴 | 🖥️ | Nessun layer testo, solo immagini |
| EXP-03 | **PDF con password** (AES-256, min 12 char) | 🔴 | 🖥️ | `verify_lock_pdf.py`: apertura solo con pwd corretta |
| EXP-04 | **TXT** (testo OCR estratto) | 🟡 | 🖥️ | Encoding UTF-8, caratteri italiani (àèéìòù) |
| EXP-05 | **DOCX** (Word modificabile) | 🟡 | 🖥️ | `verify_office.py`: struttura paragrafi, tabelle base |
| EXP-06 | **XLSX** (Excel: pagina/riga, no colonne/formule) | 🟡 | 🖥️ | Righe per pagina OCR, celle unite se necessario |
| EXP-07 | **PPTX** (PowerPoint: una slide per pagina) | 🟡 | 🖥️ | Immagine sfondo + textbox testo OCR |
| EXP-08 | **JPG** (singola pagina o multiplo zip) | 🟢 | 🖥️ | Qualità originale mantenuta |
| EXP-09 | Condivisione via FileProvider (intent `ACTION_SEND`) | 🟡 | 📱 | Solo condivisione esplicita, no auto-share |
| EXP-10 | Export documento protetto da blocco archivio | 🔴 | 📱 | Richiede sblocco prima di export |

---

## 2. Import PDF

| ID | Scenario | Priorità | Device | Note |
|----|----------|----------|--------|------|
| IMP-01 | Import PDF 1 pagina, no password | 🔴 | 🖥️ | Render → JPG, salvataggio archivio |
| IMP-02 | Import PDF 20 pagine (limite max) | 🔴 | 🖥️ | Tutte le pagine importate |
| IMP-03 | Import PDF 21 pagine → errore/limitazione | 🔴 | 🖥️ | Messaggio chiaro, nessuna pagina importata |
| IMP-04 | Import PDF 80 MB (limite size) | 🟡 | 🖥️ | Timeout ragionevole, memory OK |
| IMP-05 | Import PDF 81 MB → rifiuto | 🟡 | 🖥️ | Errore size, no crash |
| IMP-06 | Import PDF con password → rifiuto chiaro | 🔴 | 🖥️ | "PDF protetto non supportato" |
| IMP-07 | PDF con testo selezionabile → import come immagine (testo perso) | 🟢 | 🖥️ | Comportamento documentato |
| IMP-08 | PDF con campi modulo/firme → import solo visivo | 🟢 | 🖥️ | Nessun dato interattivo conservato |
| IMP-09 | Servizio isolato `PdfImportService` crash → app non crasha | 🔴 | 🖥️ | IsolatedProcess, recupero graceful |
| IMP-10 | Annulla import in corso → pulizia file temporanei | 🟢 | 🖥️ | Nessun file orfano |

---

## 3. OCR (5 Script)

| ID | Scenario | Priorità | Device | Note |
|----|----------|----------|--------|------|
| OCR-01 | **Latino** (italiano/inglese): documento stampato chiaro | 🔴 | 📱 | Accuratezza > 95% su testo standard |
| OCR-02 | **Cinese** (semplificato/tradizionale): documento test | 🟡 | 📱 | Riconoscimento caratteri base |
| OCR-03 | **Giapponese** (kanji + kana): documento test | 🟡 | 📱 | Script misti gestiti |
| OCR-04 | **Coreano** (hangul): documento test | 🟡 | 📱 | Blocchi sillabici |
| OCR-05 | **Devanagari** (hindi): documento test | 🟡 | 📱 | Congiunzioni caratteri |
| OCR-06 | Selezione script corretta prima di OCR | 🔴 | 🖥️ | UI mostra 5 opzioni, default latino |
| OCR-07 | OCR su scansione ruotata → testo orientato correttamente | 🟡 | 📱 | Rotazione gestita pre-OCR |
| OCR-08 | OCR su immagine bassa qualità → gestione errori | 🟢 | 📱 | Messaggio "testo non rilevato" |
| OCR-09 | Copia testo OCR negli appunti | 🟢 | 🖥️ | Clipboard system funzionale |
| OCR-10 | OCR offline (nessuna rete richiesta) | 🔴 | 📱 | Modalità aereo, funzionamento completo |
| OCR-11 | Scrittura a mano → non garantita, messaggio appropriato | 🔵 | 📱 | Non bloccante, solo avviso |

---

## 4. QR Scanner

| ID | Scenario | Priorità | Device | Note |
|----|----------|----------|--------|------|
| QR-01 | Scansione QR da camera (home → "Scansiona QR") | 🔴 | 📱 | Risultato testo copiabile |
| QR-02 | Lettura QR da pagina già in archivio | 🟡 | 🖥️ | Tap pagina → "Leggi QR" |
| QR-03 | **Link HTTP/HTTPS → NON si apre automaticamente** | 🔴 | 📱 | Solo testo mostrato, user decide |
| QR-04 | QR con testo semplice (non URL) → mostra testo | 🟢 | 📱 | Copia in clipboard |
| QR-05 | QR vCard, WiFi, email → parsing base opzionale | 🔵 | 📱 | Mostra campi parsati |
| QR-06 | Camera QR: download iniziale Google Play Services | 🟡 | 📱 | Primo avvio, gestione attesa |
| QR-07 | Annulla scansione QR → ritorno home | 🟢 | 📱 | Nessun lato-effetto |

---

## 5. Strumenti Foto

### 5.1 Misura (PhotoMeasure)

| ID | Scenario | Priorità | Device | Note |
|----|----------|----------|--------|------|
| MIS-01 | Calibrazione 2 punti + distanza nota (es. carta credito 85.6mm) | 🔴 | 📱 | Foto frontale, piano stesso |
| MIS-02 | Misura distanza tra 2 punti oggetto | 🔴 | 📱 | Output in mm/cm, stima 2D |
| MIS-03 | Misura area (poligono 4+ punti) | 🟡 | 📱 | Calcolo area piano |
| MIS-04 | Reset calibrazione / nuova foto | 🟢 | 📱 | Stato pulito |
| MIS-05 | Avviso: "stima 2D, no AR, no uso sicurezza/lavoro/acquisti" | 🔴 | 📱 | Visibile in UI |
| MIS-06 | Non altera scansione salvata in archivio | 🟢 | 🖥️ | Tool separato |

### 5.2 Conta (PhotoCount)

| ID | Scenario | Priorità | Device | Note |
|----|----------|----------|--------|------|
| CNT-01 | Tap su oggetto → marcatore numerato (1, 2, 3...) | 🔴 | 📱 | Contatore incrementale |
| CNT-02 | Rimuovi ultimo marcatore (undo) | 🟡 | 📱 | Decremento contatore |
| CNT-03 | Reset conteggio | 🟢 | 📱 | Torna a 0 |
| CNT-04 | Esporta foto con marcatori sovrapposti | 🟢 | 📱 | JPG con overlay numeri |
| CNT-05 | Conteggio manuale assistito (non automatico) | 🟢 | 📱 | UI chiarisce limitazione |

### 5.3 Documenti Identità

| ID | Scenario | Priorità | Device | Note |
|----|----------|----------|--------|------|
| IDD-01 | Guida acquisizione fronte carta identità | 🟡 | 📱 | Overlay sagoma, istruzioni |
| IDD-02 | Guida acquisizione retro carta identità | 🟡 | 📱 | Overlay sagoma diversa |
| IDD-03 | Guida acquisizione pagina passaporto (foto + MRZ) | 🟡 | 📱 | Area MRZ evidenziata |
| IDD-04 | Salvataggio 2/3 immagini in archivio come documento unico | 🟡 | 🖥️ | Ordine: fronte, retro, (passaporto) |
| IDD-05 | **Non legge chip NFC, non verifica identità, non invia** | 🔴 | 📱 | Disclaimer visibile |
| IDD-06 | Non altera scansioni esistenti | 🟢 | 🖥️ | Tool separato |

---

## 6. Blocco Archivio & Backup Cifrato

### 6.1 Blocco Archivio (ArchiveGate - Biometria/PIN)

| ID | Scenario | Priorità | Device | Note |
|----|----------|----------|--------|------|
| LCK-01 | Attiva blocco: scegli biometria (impronta/volto) | 🔴 | 📱 | `USE_BIOMETRIC` permission |
| LCK-02 | Attiva blocco: scegli PIN (min 4 cifre) | 🔴 | 📱 | Fallback se biometria non disponibile |
| LCK-03 | Accesso archivio bloccato → richiesta autenticazione | 🔴 | 📱 | BiometricPrompt o PIN dialog |
| LCK-04 | Autenticazione riuscita → accesso archivio | 🔴 | 📱 | Sessione valida fino a lock timeout |
| LCK-05 | Autenticazione fallita (3 tentativi) → blocco temporaneo | 🟡 | 📱 | Android gestisce lockout |
| LCK-06 | Disattiva blocco → archivio accessibile senza auth | 🔴 | 🖥️ | Preferenza persistita |
| LCK-07 | **Blocco limita accesso APP, NON cifra dati a riposo** | 🔴 | 🖥️ | Verifica filesystem: file leggibili se root/backup |
| LCK-08 | Cambio metodo (biometria ↔ PIN) | 🟡 | 📱 | Ri-autenticazione richiesta |
| LCK-09 | Timeout sessione (configurabile?) → richiede nuova auth | 🟢 | 📱 | Test attesa + rientro app |
| LCK-10 | Disinstalla/reinstalla app → blocco disattivato (preferenza persa) | 🟢 | 📱 | Comportamento standard Android |

### 6.2 Backup Cifrato (ArchiveBackup - AES-GCM)

| ID | Scenario | Priorità | Device | Note |
|----|----------|----------|--------|------|
| BAK-01 | Crea backup: passphrase ≥ 12 caratteri | 🔴 | 🖥️ | Validazione lunghezza, caratteri speciali OK |
| BAK-02 | Passphrase < 12 char → rifiuto con messaggio chiaro | 🔴 | 🖥️ | Min 12, max ragionevole (es. 128) |
| BAK-03 | Backup include: documenti, cartelle, metadati, ordine | 🔴 | 🖥️ | `verify_lock_gate.py` / fixture |
| BAK-04 | File backup `.cbak` (o estensione app) generato | 🔴 | 🖥️ | Condivisibile via FileProvider |
| BAK-05 | Ripristino backup corretto → documenti in archivio | 🔴 | 🖥️ | **Non sovrascrive** esistenti (nuove copie) |
| BAK-06 | Ripristino con passphrase errata → errore, nessun dato | 🔴 | 🖥️ | AES-GCM auth tag fallisce |
| BAK-07 | Ripristino backup corrotto/modificato → errore integrità | 🟡 | 🖥️ | GCM tag verification |
| BAK-08 | Backup grande (molti documenti) → performance OK | 🟡 | 🖥️ | Progress indicator, no ANR |
| BAK-09 | **Nessun servizio recupero passphrase** → disclaimer UI | 🔴 | 🖥️ | "Conserva la passphrase, non recuperabile" |
| BAK-10 | Backup su dispositivo senza blocco archivio → funziona | 🟢 | 🖥️ | Indipendenti |

---

## 7. Aggiornamenti da GitHub (CartaUpdate)

| ID | Scenario | Priorità | Device | Note |
|----|----------|----------|--------|------|
| UPD-01 | Tap "Aggiorna" (arancione, top-right) → check release stabili | 🔴 | 📱 | Solo repo ufficiale `dona70778-prog/CartaScan` |
| UPD-02 | Nessuna release nuova → "App aggiornata" | 🟢 | 📱 | VersionCode confronto |
| UPD-03 | Release nuova trovata → mostra: versione, size, changelog | 🔴 | 📱 | UI dettagli release |
| UPD-04 | Download APK → verifica **SHA-256** match release assets | 🔴 | 📱 | Controllo integrità download |
| UPD-05 | Verifica **firma APK** (certificato) match versione precedente | 🔴 | 📱 | Continuità beta→stable |
| UPD-06 | Verifica **package name** `it.cartascan.app` | 🔴 | 📱 | Anti-spoofing |
| UPD-07 | Verifica **versionCode** > corrente | 🔴 | 📱 | No downgrade |
| UPD-08 | Installazione → conferma utente sistema Android | 🔴 | 📱 | `REQUEST_INSTALL_PACKAGES` |
| UPD-09 | Annulla installazione → APK eliminato, app corrente attiva | 🟢 | 📱 | Pulizia file temp |
| UPD-10 | Errore rete/timeout → messaggio, retry disponibile | 🟡 | 📱 | Gestione graceful |
| UPD-11 | **Nessun dato documento inviato** durante check | 🔴 | 📱 | Solo HTTP GET release API |
| UPD-12 | `-PcartascanBetaContinuity=true` solo macchina pubblicazione | 🔵 | N/A | Build-time, non test runtime |

---

## 8. Privacy & Hardening

| ID | Scenario | Priorità | Device | Verifica |
|----|----------|----------|--------|----------|
| PRV-01 | **Nessun account/registrazione** richiesta all'avvio | 🔴 | 🖥️ | Cold start → home diretta |
| PRV-02 | **Nessuna sincronizzazione** cloud/backup auto | 🔴 | 🖥️ | Nessuna rete in background (monitor `adb logcat`) |
| PRV-03 | **Nessuna telemetria/analytics** (no Firebase, no Crashlytics) | 🔴 | 🖥️ | `grep -r "analytics\|telemetry\|crashlytics" --include="*.java"`) |
| PRV-04 | `android:allowBackup="false"` in Manifest | 🔴 | 🖥️ | `adb backup` fallisce per package |
| PRV-05 | `FLAG_SECURE` su Activity → screenshot/recording bloccati | 🔴 | 📱 | `adb exec-out screencap` → nero / errore |
| PRV-06 | `android:usesCleartextTraffic="false"` → solo HTTPS | 🔴 | 🖥️ | Network security config |
| PRV-07 | `PdfImportService` `android:isolatedProcess="true"` | 🟡 | 🖥️ | `ps -A | grep isolated` durante import |
| PRV-08 | FileProvider `android:exported="false"` + `grantUriPermissions` | 🟡 | 🖥️ | Solo intent espliciti con `FLAG_GRANT_READ_URI_PERMISSION` |
| PRV-09 | Condivisione → solo `ACTION_SEND`/`ACTION_SEND_MULTIPLE` espliciti | 🟢 | 📱 | No `ACTION_VIEW` auto su file interni |
| PRV-10 | Disinstalla app → archivio locale eliminato (nessun residuo) | 🟢 | 📱 | `adb shell ls /data/data/it.cartascan.app` post-uninstall |
| PRV-11 | Permessi minimi: INTERNET, USE_BIOMETRIC, REQUEST_INSTALL_PACKAGES | 🔴 | 🖥️ | `aapt dump permissions` → solo 3 permessi |
| PRV-12 | Nessun accesso foto/contatti/posizione senza selezione utente | 🔴 | 📱 | Runtime permission solo camera per scansione/QR |

---

## Matrice Device Richiesto per Release

| Area | 📱 Device Fisico | 🖥️ Emulatore | Note |
|------|------------------|--------------|------|
| Camera/Scansione ML Kit | **Obbligatorio** | ❌ | ML Kit Document Scanner richiede camera reale |
| Biometria (impronta/volto) | **Obbligatorio** | ⚠️ Limitato | Emulatore: solo PIN, no biometria hardware |
| Google Play Services (QR scanner download) | **Obbligatorio** | ⚠️ Parziale | Emulatore con Play Services immagine |
| OCR on-device | ✅ Funziona | ✅ Funziona | ML Kit Text Recognition v2 offline |
| PDF Import/Export | ✅ Funziona | ✅ Funziona | Pure Java/Kotlin, no hardware |
| Office Export (DOCX/XLSX/PPTX) | ✅ Funziona | ✅ Funziona | Libreria interna OOXML |
| Backup/Restore AES-GCM | ✅ Funziona | ✅ Funziona | Crypto standard Java |
| GitHub Updates (network) | ✅ Funziona | ✅ Funziona | Richiede connessione Internet |
| FLAG_SECURE / Screenshot block | **Obbligatorio** | ⚠️ Parziale | Emulatore: alcuni flag non applicati |
| allowBackup=false | ✅ Verificabile | ✅ Verificabile | `adb backup` test |

---

## Strategia Esecuzione

### Sprint 1: Core Funzionale (Critico)
1. SCAN-01, SCAN-02, SCAN-05
2. ARC-01, ARC-02, ARC-05
3. EDI-01, EDI-03, EDI-04
4. EXP-01, EXP-02, EXP-03
5. OCR-01, OCR-06, OCR-10
6. LCK-01, LCK-03, LCK-07
7. BAK-01, BAK-05, BAK-06
8. PRV-01, PRV-02, PRV-04, PRV-05, PRV-11

### Sprint 2: Formati & Import (Alto)
1. EXP-04, EXP-05, EXP-06, EXP-07
2. IMP-01, IMP-02, IMP-03, IMP-06, IMP-09
3. OCR-02, OCR-03, OCR-04, OCR-05 (se device con lingue)
4. QR-01, QR-03
5. UPD-01, UPD-04, UPD-05, UPD-08

### Sprint 3: Strumenti Foto & Edge Case (Medio/Basso)
1. MIS-01, MIS-02, MIS-05
2. CNT-01, CNT-04
3. IDD-01, IDD-04, IDD-05
4. Restanti test medio/basso

---

## Automazione Esistente (CI/Local)

```powershell
# Build debug
.\gradlew.bat :app:assembleDebug

# Verifica PDF ricercabile (richiede pypdf, pymupdf)
python tools/verify_searchable.py

# Verifica export Office
python tools/verify_office.py

# Verifica PDF con password
python tools/verify_lock_pdf.py

# Verifica blocco archivio
python tools/verify_lock_gate.py

# Test aggiornamenti
python tools/CartaUpdateTest.py
```

> **Nota**: Le fixture Python/Java verificano struttura file generati, **non sostituiscono** test su device fisico per camera, biometria, Google Play Services, FLAG_SECURE.

---

## Criteri Accettazione Release

| Criterio | Soglia |
|----------|--------|
| Test 🔴 Critici | 100% pass su device fisico |
| Test 🟡 Alti | 100% pass (device/emulatore) |
| Test 🟢 Medi | ≥ 90% pass |
| Crash/ANR | 0 tollerati |
| Privacy leak (rete, backup, screenshot) | 0 tollerati |
| Firme APK / SHA-256 | Verificate su build release |

---

## Allegati

- `tools/PageEditor-checklist.md` → checklist editor dettagliata
- `tools/verify_*.py` → script verifica automatica output
- `docs/images/` → mockup UI per riferimento visivo
- `Prova-CartaScan-2-pagine.pdf` → fixture import test

---

*Generato per CartaScan v1.2.0-beta — Tester QA: Jack*