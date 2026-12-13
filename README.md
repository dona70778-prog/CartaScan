# CartaScan · Android
Scanner di documenti originale in italiano, separato da iScanner e AppTecnico. Non serve un account; scansioni e backup non vengono sincronizzati su un server. Il tasto Aggiorna consulta GitHub senza inviare i documenti.

## Flusso
- Scansiona: usa lo scanner ufficiale Google ML Kit, con inquadratura della pagina, ritaglio, correzione prospettica, rotazione, filtri e scansione multipagina. Il primo uso può richiedere rete e Google Play Services.
- Importa foto: alternativa che passa dal selettore di Android senza lo scanner automatico. Fino a 20 pagine per documento.
- I documenti restano nell’archivio privato di CartaScan. Rinomina, ruota, riordina o rimuovi una pagina dalla scheda.
- OCR locale per testo in alfabeto latino, copiabile o esportabile come TXT UTF-8; non garantisce il riconoscimento di tabelle o scrittura a mano. Per cercare o selezionare il testo, scegli PDF ricercabile. L’aspetto della scansione resta visibile e il testo OCR viene aggiunto come livello invisibile. In alternativa scegli PDF immagine, senza OCR.
- Importa un PDF esistente (massimo 20 pagine e 80 MB, senza password): copia le pagine come immagini in un processo isolato. Non sovrascrive il PDF originale e non mantiene il testo selezionabile, i campi interattivi o le firme nella nuova copia.
- Unisci due documenti in una nuova copia: gli originali restano intatti.
- Salva un PDF multipagina nell’app File o condividi PDF/JPG da Android. Non importa archivi AppTecnico né estrae schede clienti. Per una distinta, si può condividere il JPG ed eventualmente importarlo da galleria nell’app che lo supporta.

## Funzioni

- Modifica una pagina su una nuova copia: firma disegnata, testo, filigrana, oscuramento opaco e annullamento. Non è una firma digitale qualificata. L’originale resta intatto: per non divulgare informazioni oscurate condividi solo la copia modificata.
- Organizza per cartella, cerca per nome, oppure estrai alcune pagine in un nuovo documento.
- **PDF immagine con password** crea una copia protetta AES-256 e richiede la password per aprirla. Non modifica il PDF originale. L’opzione è distinta dal PDF ricercabile.
- **Protezione e backup**: blocco facoltativo con credenziali Android; non cifra l’archivio sul telefono. Il backup esportato invece è cifrato, richiede una frase di almeno 12 caratteri e non è sincronizzato. Il ripristino non sovrascrive i documenti esistenti.
- Esporta l’OCR in **DOCX, XLSX e PPTX**. I risultati sono modificabili, non repliche dell’impaginato: Excel ordina il testo per pagina e riga senza inventare le colonne di una tabella.
- La modalità fronte/retro limita la scansione a due facciate, non fa verifica d’identità. **Leggi QR** mostra il testo di un codice da una pagina senza aprire collegamenti.
- **Aggiorna**, in alto a destra, controlla solo le release stabili della repository pubblica [CartaScan](https://github.com/dona70778-prog/CartaScan). Prima dell’installatore verifica dimensione, SHA-256, versione, pacchetto e firma. Non installa in automatico. Finché non c’è un rilascio stabile indica che non ci sono aggiornamenti.
- Non sono inclusi cloud, analisi matematica o conteggio automatico degli oggetti.

## Home e lettore QR diretto

La home riunisce scansione, importazione e ricerca nell’archivio. **Scansiona QR** apre la fotocamera tramite Google Play Services, senza creare un documento. Mostra il contenuto come testo e permette di copiarlo; non apre né registra automaticamente collegamenti. Al primo avvio il componente Google Code Scanner può richiedere Internet. La lettura da immagini già importate rimane disponibile. [Documentazione Google](https://developers.google.com/ml-kit/vision/barcode-scanning/code-scanner).

## Novità della 1.1 beta

La home usa una palette grigio acciaio e argento con icone illustrate originali per scanner, QR, importazione, documenti, backup e archivio. I pulsanti mantengono le etichette; Aggiorna resta arancione in alto a destra. In home, Word, Excel e PowerPoint aprono direttamente la scelta di una scansione per quel formato.

### OCR esteso, documenti d’identità e strumenti foto

- **Scrittura OCR** sceglie latino, cinese, giapponese, coreano o devanagari. I modelli inclusi funzionano sul dispositivo per testo copiabile, TXT e Office. Il testo del PDF ricercabile resta in scrittura latina per compatibilità.
- **Documenti d’identità** guida la scansione di due facciate per la carta o una pagina per il passaporto. Non legge il chip, non verifica l’identità e non invia il documento.
- **Strumenti foto**: misura stimata di lunghezza o area con distanza di riferimento sullo stesso piano, senza misure AR. Il conteggio è manuale assistito: si toccano gli oggetti per mettere marcatori numerati. Nessuno strumento modifica la foto salvata.

## Verifica
Con JDK 17 e i pacchetti Python pypdf e pymupdf: python tools/verify_searchable.py. Il test copre ricerca, testo estraibile, caratteri italiani, 2 pagine e la resa visiva identica con o senza testo. Non sostituisce una prova OCR sulla fotocamera.

## Sviluppo
JDK 17+, Android SDK 36, Gradle 9.3.1. Impostare ANDROID_HOME alla propria installazione e aprire la cartella in Android Studio (o eseguire il wrapper, se presente): `gradlew.bat :app:assembleDebug`.
La build di prova usa la firma locale di sviluppo. La prima release GitHub mantiene lo stesso certificato per aggiornare in app dalla beta, ma ha il debug disattivato. Per la build release, l’opzione locale di continuità è -PcartascanBetaContinuity=true: usarla solo sulla macchina di pubblicazione e verificare la firma contro l’APK installato in precedenza. Non pubblicare chiavi o password. Non è una distribuzione Play Store. Esportare i documenti prima di disinstallare: l’archivio locale viene rimosso con l’app.

Fonti per l’SDK: https://developers.google.com/ml-kit/vision/doc-scanner/android e https://developers.google.com/ml-kit/vision/text-recognition/v2/android .
