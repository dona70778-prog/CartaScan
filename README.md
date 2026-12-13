# CartaScan · Android
Scanner di documenti originale in italiano, separato da iScanner e AppTecnico. Nessun account o servizio cloud nell’app. Non condivide dati finché non scegli Salva o Condividi.

## Flusso
- Scansiona: usa lo scanner ufficiale Google ML Kit, con inquadratura della pagina, ritaglio, correzione prospettica, rotazione, filtri e scansione multipagina. Il primo uso può richiedere rete e Google Play Services.
- Importa foto: alternativa che passa dal selettore di Android senza lo scanner automatico. Fino a 20 pagine per documento.
- I documenti restano nell’archivio privato di CartaScan. Rinomina, ruota, riordina o rimuovi una pagina dalla scheda.
- OCR locale per testo in alfabeto latino, copiabile o esportabile come TXT UTF-8; non garantisce il riconoscimento di tabelle o scrittura a mano. Per cercare o selezionare il testo, scegli PDF ricercabile. L’aspetto della scansione resta visibile e il testo OCR viene aggiunto come livello invisibile. In alternativa scegli PDF immagine, senza OCR.
- Importa un PDF esistente (massimo 20 pagine e 80 MB, senza password): copia le pagine come immagini in un processo isolato. Non sovrascrive il PDF originale e non mantiene il testo selezionabile, i campi interattivi o le firme nella nuova copia.
- Unisci due documenti in una nuova copia: gli originali restano intatti.
- Salva un PDF multipagina nell’app File o condividi PDF/JPG da Android. Non importa archivi AppTecnico né estrae schede clienti. Per una distinta, si può condividere il JPG ed eventualmente importarlo da galleria nell’app che lo supporta.

## Verifica
Con JDK 17 e i pacchetti Python pypdf e pymupdf: python tools/verify_searchable.py. Il test copre ricerca, testo estraibile, caratteri italiani, 2 pagine e la resa visiva identica con o senza testo. Non sostituisce una prova OCR sulla fotocamera.

## Sviluppo
JDK 17+, Android SDK 36, Gradle 9.3.1. Impostare ANDROID_HOME alla propria installazione e aprire la cartella in Android Studio (o eseguire il wrapper, se presente): `gradlew.bat :app:assembleDebug`.
La build beta usa una firma di sviluppo. Non sostituisce altre app; non è pensata per Play Store. Esportare i documenti prima di disinstallare: l’archivio locale viene rimosso con l’app.

Fonti per l’SDK: https://developers.google.com/ml-kit/vision/doc-scanner/android e https://developers.google.com/ml-kit/vision/text-recognition/v2/android .
