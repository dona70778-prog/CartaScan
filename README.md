# CartaScan per Android

**Italiano** · [English](README.en.md)

Scanner di documenti per Android in italiano e inglese, con una home in **grigio acciaio e argento**, icone illustrate e un archivio sul dispositivo. Scansiona, correggi una pagina e scegli se conservare l’immagine o esportare il testo. Non serve un account.

**[Scarica CartaScan 1.4.0 da GitHub](https://github.com/dona70778-prog/CartaScan/releases/latest)** · Android 9 o successivo · `it.cartascan.app`

## Novità della 1.4.0

- **Leggi ad alta voce** il testo riconosciuto nelle pagine: scegli la lingua di lettura tra quelle disponibili nel motore vocale Android. La disponibilità delle voci dipende dal dispositivo.
- **Unisci più PDF** importandoli in un nuovo documento. Per riordinare o estrarre singole pagine, importale prima e usa gli strumenti della scheda nell’archivio. L’importazione crea pagine immagine, non una copia identica al PDF originale.
- **Importa immagini e PDF da archivi**: la versione include un lettore ZIP/7z. Gli ZIP con password non sono supportati; il codice prevede l’inserimento della password per i 7z, ma la compatibilità dei 7z protetti su Android non è stata verificata.

[Note della release 1.4.0](https://github.com/dona70778-prog/CartaScan/releases/tag/v1.4.0)

## Strumenti per lavorare su più documenti

- **Importa Office** da DOCX, XLSX e PPTX per estrarre il testo sul dispositivo; grafica, formule e impaginazione non vengono ricostruite.
- **Converti più immagini in un PDF A4**, comprimi un PDF scegliendo tra tre livelli di qualità oppure metti più documenti in **coda OCR**.
- **Esporta in uno ZIP multiformato** con PDF, JPG, TXT e file Office selezionati. È un pacchetto di condivisione, non il backup cifrato dell’archivio.
- **Annota le pagine** con evidenziatore, forme, frecce e timbri. Per partire da un modello, trovi biglietto da visita, ricevuta e contratto con esportazione DOCX.

Usa **Lingua** nella home per scegliere italiano o inglese. La lingua dell’interfaccia, la scrittura OCR e la voce di lettura sono impostazioni distinte. Le schermate di Android o dello scanner Google possono seguire la lingua del telefono.

## Da una foto a un documento

1. **Scansiona** con Google ML Kit per ritagliare i bordi, correggere la prospettiva, ruotare e applicare filtri. Puoi acquisire fino a 20 pagine. In alternativa, usa **Importa foto** con il selettore di Android, oppure **Foto da File** per sfogliare i file. Il componente di scansione di Google Play Services può richiedere Internet al primo utilizzo.
2. **Organizza** nell’archivio privato: cerca per nome, usa le cartelle, rinomina e riordina le pagine. Puoi estrarre alcune pagine o unire due documenti in una nuova copia.
3. **Modifica** una copia con testo, firma disegnata, filigrana o oscuramento opaco. La firma disegnata non è una firma digitale; se vuoi nascondere dei dati, condividi solo la copia modificata, non l’originale.
4. **Esporta** in PDF multipagina o condividi PDF e JPG con le app Android. Per ricavare testo e renderlo modificabile, usa l’OCR locale.

## OCR, PDF e Office

| Formato | Cosa ottieni |
| --- | --- |
| **TXT** e copia negli appunti | Testo OCR sul dispositivo, con scelta tra latino, cinese, giapponese, coreano e devanagari. |
| **PDF ricercabile** | Aspetto della scansione intatto e un livello di testo invisibile per ricerca e selezione. Il testo in questo formato usa la scrittura latina. |
| **PDF immagine** | Pagine come immagini; l’opzione separata **con password** genera una copia AES-256. Non rende il PDF ricercabile. |
| **Word · Excel · PowerPoint** | DOCX, XLSX e PPTX modificabili dall’OCR. I tre pulsanti sulla home aprono la scelta del documento. Excel dispone il testo per pagina e riga, senza ricostruire colonne e formule. |

L’OCR non garantisce il riconoscimento di scrittura a mano, tabelle o impaginati complessi. L’importazione di PDF senza password crea copie delle pagine come immagini (fino a **20 pagine e 80 MB**): non conserva testo selezionabile, campi interattivi o firme preesistenti. Il file originale non viene modificato.

## QR, documenti d’identità e strumenti foto

- **Scansiona QR** dalla home oppure leggi un codice da una pagina già importata. Il risultato viene mostrato come testo copiabile: **i collegamenti non si aprono mai automaticamente**. La fotocamera QR usa un componente Google Play Services che potrebbe richiedere un download iniziale.
- **Documenti d’identità** guida l’acquisizione delle due facciate della carta o di una pagina del passaporto. Non legge chip, non verifica l’identità e non spedisce il documento.
- **Misura**: calibra la foto indicando due punti e una distanza nota. Riferimento e oggetto devono essere sullo stesso piano, in una foto frontale. Distanza e area sono stime 2D: niente AR e niente uso per misure di sicurezza, lavoro o acquisti.
- **Conta**: tocca ogni oggetto per aggiungere un marcatore numerato. Il conteggio è manuale assistito, non automatico. Gli strumenti foto non alterano la scansione salvata.

## Privacy, protezioni e aggiornamenti

- Le scansioni restano nell’archivio privato dell’app. L’OCR avviene sul telefono; CartaScan non sincronizza documenti o backup e non richiede un account. L’eventuale condivisione avviene su tua scelta tramite Android.
- Il **blocco archivio** usa le credenziali Android se attivato. Limita l’accesso dall’app, ma **non cifra l’archivio locale**. L’esportazione del **backup cifrato** usa AES-GCM e una frase di almeno 12 caratteri, che devi conservare: non c’è un servizio per recuperarla. Il ripristino non sovrascrive i documenti esistenti.
- **Aggiorna**, il pulsante arancione **in alto a destra**, cerca soltanto le release stabili della repository ufficiale su GitHub senza inviare i tuoi documenti. Verifica dimensione, SHA-256, versione, pacchetto e firma dell’APK; l’installazione richiede la tua conferma in Android. Prima di disinstallare, esporta un backup: rimuovere l’app cancella il suo archivio locale.
- CartaScan è un progetto autonomo, non una versione di iScanner o AppTecnico. Non importa gli archivi AppTecnico e non estrae schede clienti. Se serve, puoi condividere esplicitamente un JPG con un’app compatibile.

## Galleria

**Mockup illustrativi dell’interfaccia, non schermate catturate su Galaxy.** I dati mostrati sono fittizi.

| Home in acciaio | Modifica pagina | Esportazione Office |
| --- | --- | --- |
| [<img src="docs/images/home-acciaio.png" width="270" alt="Mockup della home CartaScan in acciaio con scanner, QR, archivio e pulsante Aggiorna">](docs/images/home-acciaio.png) | [<img src="docs/images/editor.png" width="270" alt="Mockup dell’editor di pagina con anteprima e strumenti di modifica">](docs/images/editor.png) | [<img src="docs/images/office.png" width="270" alt="Mockup della scelta di esportazione Word, Excel e PowerPoint">](docs/images/office.png) |

## Sviluppo e verifica

App Android nativa in Java. Requisiti: **JDK 17+**, **Android SDK 36** e **Gradle 9.3.1** tramite wrapper. Il progetto usa `minSdk 28`, `targetSdk 35`; la release 1.4.0 ha `versionCode 14`. Configura `ANDROID_HOME` o apri il progetto in Android Studio.

```powershell
.\gradlew.bat :app:assembleDebug
python tools/verify_searchable.py
python tools/verify_office.py
```

Per il test PDF servono `pypdf` e `pymupdf`. Le fixture controllano tra l’altro estrazione, caratteri italiani, resa del PDF e struttura dei documenti Office; non sostituiscono una prova della fotocamera su un telefono. La build debug è di sviluppo. Per riprodurre la continuità di firma dal canale beta, `-PcartascanBetaContinuity=true` va usato solo nella macchina di pubblicazione già configurata, verificando il certificato contro la versione precedente. Non pubblicare chiavi o password. L’APK stabile non è debuggable; il progetto non è distribuito tramite Google Play.

Riferimenti tecnici: [scanner documenti](https://developers.google.com/ml-kit/vision/doc-scanner/android) · [riconoscimento del testo](https://developers.google.com/ml-kit/vision/text-recognition/v2/android) · [lettore QR](https://developers.google.com/ml-kit/vision/barcode-scanning/code-scanner).
