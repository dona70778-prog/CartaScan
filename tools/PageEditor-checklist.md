# PageEditor: verifica sul Galaxy

Usare un documento fittizio di due pagine. Il collaudo include l’integrazione dell’app, non solo il sorgente:
1. Aprire l’editor, disegnare una firma sulla prima pagina ed eseguire Annulla ultimo. La firma sparisce. Disegnarne una nuova: è un tratto grafico, non una firma digitale.
2. Inserire testo e filigrana, spostarli con il dito, poi annullare lo spostamento. Controllare che la posizione in anteprima corrisponda alla copia.
3. Coprire completamente un codice fittizio con Oscura lasciando margine. Salvare la copia, chiudere e riaprire l’app. Controllare che il riquadro sia nero e che il codice non sia ricercabile o selezionabile nel PDF ricercabile della copia. Verificare che l’originale, separato, non sia cambiato.
4. Primo piano: ripetere su pagina ruotata e provare Esci senza salvare. La copia non si crea e l’archivio non cambia.
5. Condividere solo la copia corretta; non creare collegamenti al PDF o al JPG originale quando si condivide una pagina oscurata.

Verifica automatica fatta per il modulo: compilazione Java con Android SDK 36. La resa grafica, il tocco e la prova OCR sul telefono non sono stati emulati.
