# Changelog

Le novità di ogni versione di ProDraw. La sezione della versione pubblicata diventa il testo della release su GitHub.

## 0.18 - 2026-12-30

### Novità
- **Punta girata a caso a ogni tratto**: ogni tratto comincia con un'angolazione diversa e la tiene fino in fondo. È un'alternativa alla rotazione casuale, che cambia a ogni timbro.
- **Segui il tratto, quanto vuoi**: la punta può girare con la linea solo in parte, o al contrario. Prima era solo acceso o spento.
- **Solo più chiaro, solo più scuro**: la variazione casuale di luminosità si può tenere in un verso solo, a ogni timbro o a ogni tratto.
- **Attacco legato alla penna**: nel colore bagnato, quanto colore resta sulla tela può dipendere dall'inclinazione o dalla pressione.
- **Grane separate per metallo e ruvidità** sui modelli 3D, ognuna con la sua scala.

### Cambiato
- Importando un `.brush` si leggono la rotazione a ogni tratto, quanto la punta segue la linea, il chiaro e lo scuro separati e l'attacco legato all'inclinazione. I pennelli già importati restano come sono: per averli così vanno importati di nuovo.

### Corretto
- Sui modelli 3D, il primo tratto con una grana del materiale non ancora usata poteva stendere la trama su tutto il livello.

## 0.17 - 2026-12-30

### Novità
- **Il caso segue la penna**: dispersione, numero di timbri, profondità della grana, colore casuale e gli altri valori a caso possono dipendere da quanto si preme, da quanto è leggera la mano o da quanto si inclina la penna. Si sceglie con il pulsante accanto al cursore, nell'editor del pennello.
- **Gradualità per ogni effetto della pressione**: la dimensione può arrivare piano e l'opacità subito, o il contrario. Sta sotto la curva dell'effetto; chi non ne ha una propria segue quella comune.
- **Inizio e fine insieme**: le due estremità del tratto restano lunghe uguali, e muovendone una si muove anche l'altra. Vale anche per quelle del dito.
- **Misure di partenza per strumento**: nella scheda Proprietà si sceglie dove vanno i cursori di dimensione e opacità quando si prende il pennello, lo sfumino o la gomma.

### Cambiato
- Importando un `.brush` si leggono anche le misure per sfumino e gomma, le estremità collegate e i valori legati all'inclinazione. Dagli `.abr` si leggono dispersione, numero di timbri e grana legati a pressione e inclinazione, il numero di timbri casuale e la profondità minima e casuale della grana. I pennelli già importati restano come sono: per averli così vanno importati di nuovo.

## 0.16 - 2026-12-29

### Novità
- **Anteprima sotto la penna sospesa**: dentro il contorno si vede la punta con la sua forma, il colore e l'opacità, inclinata e girata come la penna. Si accende da Azioni › Preferenze, insieme al contorno.
- **Pressione stimata**: il contorno è largo come il tratto alla pressione scelta, invece che sempre al massimo. Conta per i pennelli che cambiano premendo.
- **Rotondità e angolo della punta** si regolano anche trascinando la sua figura, nella scheda Forma dell'editor del pennello. Ogni 15 gradi la rotazione si ferma un attimo.
- **Rese pronte**: velo leggero, medio o pieno, a strati, coprente, impasto morbido o deciso. Regolano insieme flusso, velatura e colore bagnato; il resto del pennello non cambia.
- **Un angolo d'inclinazione per ogni effetto**, colore compreso, con il pulsante accanto al cursore. Chi non ne ha uno proprio segue quello comune.
- **Punte slegate** nei pennelli doppi: la seconda può avere una misura sua in pixel, che il cursore della dimensione non cambia.

### Corretto
- Il contorno del pennello segue la sagoma della punta: per quelle piatte non è più un cerchio.

## 0.15 - 2026-12-28

### Novità
- **Penna inclinata**: l'angolo da cui comincia a contare; la gradazione, che sfuma il timbro verso il bordo come una mina usata di piatto; e quanto la grana cresce insieme al tratto che si allarga.
- **Ricerca tra punte e grane**, nell'editor del pennello: per nome o per pennello che le usa, con la figura di ognuna. Trova anche quelle dei pennelli importati, da riusare in un altro.
- **Fusioni dei livelli tra le due punte** di un pennello doppio, oltre alle cinque combinazioni che c'erano.
- **Anteprima del pennello**: pressione minima e massima, inclinazione, orientamento della penna, e se mostrare il colore bagnato. Cambiano solo il campione nell'elenco, non il tratto.
- **Grana sui modelli 3D**: segue la vista, com'era finora, oppure è stesa sulla superficie e continua uguale da ogni lato.
- **Specchi separati**: la punta si specchia a caso in orizzontale, in verticale o in entrambi i modi.

### Cambiato
- Importando un pennello `.brush` o `.abr` si distinguono i due specchi. Dai `.brush` si leggono anche gradazione, crescita della grana, grana sui modelli e fusione tra le due punte; dagli `.abr` le fusioni Scurisci, Sovrapponi e Colore schiva tra le due punte.
- Nell'editor del pennello ogni scheda si apre dall'inizio, e mentre si scrive il foglio di prova lascia il posto a ciò che si cerca.

## 0.14 - 2026-12-28

### Novità
- **Una curva di pressione per ogni effetto**: dimensione, opacità, flusso, riempimento della grana, schiacciamento, e i quattro effetti sul colore. Si apre con il pulsante accanto al cursore, nell'editor del pennello; chi non ne ha una propria segue quella comune.
- **Filtro della punta e della grana**: morbido, com'era finora; nitido, che conserva più dettaglio quando il timbro è piccolo; netto, senza sfumature, per i pennelli a quadretti.
- **Colori del foglio di prova**: automatico, il colore attuale, il secondario o uno della tavolozza in primo piano. Ogni tratto tiene il suo, sullo sfondo della tela, così si vede come due tinte si sovrappongono o si mescolano.
- **Più tavolozze insieme**: con Scegli si riordinano, si eliminano, si condividono o si trascinano in un'altra app, in un solo file `.ase`.

### Cambiato
- Importando un pennello `.brush` le curve di pressione restano com'erano disegnate, effetto per effetto, e si conserva il filtro scelto per punta e grana.

## 0.13 - 2026-12-27

### Novità
- **Scheda Accessibilità**, nelle impostazioni e nel pannello Azioni: riunisce gli aiuti per vedere, toccare e sentire. Ci si arriva anche dal benvenuto.
- **Comandi a un dito**: una pillola da trascinare dove si vuole, con annulla, ripeti, ingrandisci, sposta e adatta. Con Ingrandisci attivo un dito che si allontana dal centro avvicina la tela, e girandogli attorno la ruota. Intanto il dito non dipinge; la penna sì.
- **Lettura dello schermo**: pulsanti, cursori, colori, livelli, pennelli, fotogrammi e disegni della galleria si presentano per nome e dicono il loro stato. Ciò che si fa trascinando o tenendo premuto ha un'azione corrispondente: riordinare livelli, pennelli e colori, regolare curve, sfumature e luci, spostare e ruotare una trasformazione.
- **Contrasto alto** per il tema chiaro e per quello scuro. Si accende anche da sé, da Android 14, quando lo chiede il sistema.
- **Testi ingranditi**: righe, schede e cursori crescono con la dimensione scelta nel dispositivo. Se è molto grande, tenendo premuta un'icona se ne vede il nome in grande.
- **Nome del colore** in un avviso, prendendolo con il contagocce o da una tavolozza.
- **Suoni di conferma**: un'azione riuscita, una che non si può fare, un gesto riconosciuto.
- **Filtro del movimento per tutti i pennelli**, con quanta espressione conservare, e **partenza del tratto** dalla media dei primi punti, per la punta che trema mentre si appoggia.
- **Tocco tollerante** nei menu: conta il primo punto toccato, e un dito che scivola o un tocco ripetuto non fanno scattare altro.
- **Tastiera**: F6 passa dalla tela ai pulsanti e ritorno; lì Tab e le frecce scorrono i comandi e regolano i cursori.
- **Sposta su e giù** nelle opzioni dei livelli, con i comandi a un dito accesi, e nel menu delle tavolozze.

### Cambiato
- I cursori delle componenti di colore, a voce, si chiamano per intero: Tinta, Saturazione, Luminosità, Rosso, Verde, Blu.

### Problemi risolti
- Aprendo il pannello dei colori l'interfaccia poteva fermarsi per un momento: il disco ora si calcola molto più in fretta.

## 0.12 - 2026-12-27

### Novità
- **Grana che scorre sotto la punta**: si sceglie quanto il pennello se la trascina dietro, dalla carta ferma alla trama che si striscia, e se parte da un punto diverso a ogni timbro, a ogni tratto o mai. Può anche **crescere con la dimensione** del pennello.
- **Fine del tratto visibile mentre si disegna**, non solo alzando la penna. Si accende per ogni pennello, nella scheda Estremità.
- **Pressione graduale**: il tratto si ingrossa a poco a poco invece di seguire subito la mano.
- **Soglia di trasparenza**: dove il tratto copre abbastanza è pieno, il resto sparisce. Vale anche per la gomma.
- **Mescola per luminosità**: i colori si uniscono come luci, e tra due tinte lontane non passa il grigio.
- **Limiti di opacità** e **forza dello sfumino** per ogni pennello.
- **Punta dritta rispetto allo schermo** anche girando la tela, e **larghezza casuale** dei timbri.
- **Anteprima con un timbro solo**, e della dimensione voluta, per riconoscere i pennelli che hanno una figura.
- **Due pennelli nuovi**: Pixel e Carbone strisciato.
- **Pennelli e tavolozze verso altre app**: portati fuori dal pannello, di lato o oltre il bordo della finestra, diventano un file `.probrush` o `.ase`.
- **Trasforma, riempire la tela**: con l'aggancio acceso il pulsante Adatta copre tutta la tela invece di starci dentro.
- **Trasforma in un passo solo**, dalle impostazioni: dopo la conferma Annulla toglie l'intera trasformazione.

### Cambiato
- I file `.brush` portano anche i limiti di opacità, la fine visibile mentre si disegna e la pressione graduale.

### Problemi risolti
- Nei `.brush` la grana che scorre solo in parte diventava ferma o del tutto trascinata: ora mantiene la misura scelta dall'autore.

## 0.11 - 2026-12-27

### Novità
- **Pennelli da provare prima di salvarli**: con l'editor aperto si disegna sulla tela con il pennello che si sta ritoccando, con la sua dimensione e la sua opacità.
- **Foglio di prova** nell'editor dei pennelli: i tratti fatti lì si ridisegnano a ogni ritocco e non toccano il disegno. Si può ingrandire.
- **Anteprime del colore bagnato e dello sfumino**: il tratto attraversa del colore già steso, e si vede come lo trascina.
- **Pressione in punta**: alle estremità del tratto è come premere sempre meno, e cambia tutto ciò che il pennello lega alla pressione. C'è anche per il dito, e si legge dai file `.brush`.
- **Tavolozze da riordinare** trascinandole, e da duplicare.
- **Colori da spostare** dentro la tavolozza o in un'altra, tenendoli premuti; dallo stesso menu si sostituiscono con il colore attuale, si rinominano e si tolgono.
- **Tavolozze con i nomi**: ogni colore è una scheda con il suo nome, dato da ProDraw o scelto da te. I nomi si leggono dai file `.ase`, `.aco` e `.gpl` e finiscono nelle tavolozze condivise.

### Cambiato
- Tenere premuto un colore di una tavolozza apre un menu, invece di toglierlo subito.

### Problemi risolti
- Aprendo i colori o un altro pannello mentre si modificava un pennello, i ritocchi andavano persi: ora si ritrova l'editor com'era.

## 0.10 - 2026-12-27

### Novità
- **Colore bagnato** con attacco (quanto colore resta sulla tela), grado (quanto risalta la trama della punta), sfocatura e bagnato casuale. La sfocatura scioglie il colore già steso; sfocatura e grado valgono anche per lo sfumino.
- **Due pennelli nuovi**: Olio grezzo e Bagnato su bagnato.
- **Spaziatura e numero di timbri casuali**, e spaziatura che cambia con la velocità.
- **Profondità della grana** casuale, con un minimo, e grana che si riempie premendo o inclinando la penna.
- **Pressione e inclinazione sul flusso**, tenendo conto di quanti timbri si sovrappongono: a metà pressione il tratto copre a metà.
- **Filtro del movimento**: toglie i tremolii allo stesso modo a ogni velocità, e un cursore ne lascia tornare una parte.
- **Estremità diverse per il dito**, e punta da sottile a tozza.
- **Texture ripetibili** da una foto: i bordi si fondono o si specchiano, la luce si uniforma e l'anteprima mostra la ripetizione.
- **Foto dell'autore** su pennelli e disegni. Si legge anche dai `.brushset`.
- **Contorno sotto la penna** scelto per ogni pennello.
- I file `.brush` e `.brushset` portano anche le estremità per il dito, il filtro del movimento, la sfocatura e le altre regolazioni nuove.

### Problemi risolti
- La punta del tratto tremolava mentre si disegnava con i pennelli a flusso casuale, specchiati a caso o con la grana che segue la punta.

## 0.9 - 2026-12-27

### Novità
- **Pennelli da riordinare** trascinandoli, dentro la raccolta o verso un'altra. Si riordinano anche le raccolte e le librerie.
- **Più pennelli insieme**: si scorre verso destra per sceglierli, poi si spostano, copiano, duplicano, condividono o eliminano in una volta.
- **Librerie intere da condividere**: un solo file `.probrush` tiene raccolte, ordine e icone, e chi lo apre ritrova la libreria com'era. I file con più raccolte dentro si dividono da soli.
- **Icone delle raccolte**, da scegliere tra una trentina.
- **Un livello da solo**: tenendo premuto l'occhio di un livello o di un gruppo si vede solo quello, e tenendolo premuto di nuovo torna tutto com'era.
- **Soglia del riempimento con il dito giù**: ci si ferma sulla tela con un colore in mano, si riempie, e spostandosi di lato si regola la soglia.
- **Un pixel alla volta** in Trasforma, toccando fuori dal riquadro dalla parte in cui spostarlo. La barra dice anche la posizione.
- **Passi di Trasforma** nella cronologia anche dopo l'uscita, uno per uno.
- **Annulla in Fluidifica**, spinta per spinta, con i pulsanti o con i soliti gesti. Comprende il cursore e l'azzeramento.
- **Tavolozza in vista** in tutte le schede del colore, scelta con la puntina.

### Problemi risolti
- Un gesto interrotto in Fluidifica lasciava la spinta fatta fino a quel momento.
- Sul telefono il pannello dei colori copriva la tela mentre si trascinava un colore, e tagliava il bordo del disco.

## 0.8 - 2026-12-27

### Novità
- **Trasforma a numeri**: larghezza, altezza e angolo si scrivono, con le proporzioni legate o libere. Si apre dal righello o toccando una maniglia.
- **Annulla in Trasforma** un passo alla volta, con i pulsanti o con i soliti gesti, senza uscire.
- **Riquadro da girare da solo** in Trasforma, per allinearlo a un contenuto inclinato, e da raddrizzare.
- **Altera**: quando la griglia si ripiega si sceglie, punto per punto, se quella parte sta davanti, in mezzo o dietro.
- **Livello dal tocco**: un tocco sulla tela sceglie il livello che c'è in quel punto, con un elenco se sono più di uno. È anche un'azione per i gesti e il menu rapido.
- **Contagocce** su tutta l'immagine o solo sul livello attivo. Un secondo dito passa dall'uno all'altro.
- **Ultima selezione** da riprendere, tenendo premuto Selezione o dalla sua barra.
- **Librerie di pennelli**: se ne creano altre oltre a quella di ProDraw, e pennelli e raccolte si spostano o si copiano dall'una all'altra.
- **Cestino dei pennelli**: quelli eliminati si recuperano entro 30 giorni.
- **Recenti**: i pennelli si fissano in cima, si tolgono uno a uno o si svuotano tutti.
- **Stesso pennello** su pennello, sfumino e gomma, tenendo premuta l'icona dello strumento.
- **Colori da trascinare** dal pannello alla tela per riempire, da cronologia, tavolozze e armonie. La cronologia si può svuotare.
- **Fluidifica**: un cursore riduce tutta la deformazione fatta, e un pulsante la azzera.

### Problemi risolti
- In Trasforma, un secondo dito appoggiato durante il trascinamento lasciava il riquadro spostato a metà.
- Aprire e chiudere Trasforma senza muovere nulla lasciava un passo vuoto da annullare e toglieva la selezione.

## 0.7 - 2026-12-27

### Novità
- **Ritaglio** con rotazione da -45° a 45° e griglia dei terzi, proporzioni bloccate (come la tela, 1:1, 5:4, 4:3, 3:2, 16:9, foglio A, o quelle attuali), scambio tra larghezza e altezza, e aggancio ai bordi e al centro della tela e dei contenuti. Dopo una rotazione “Togli gli angoli vuoti” stringe il riquadro quanto basta.
- **Dimensione del pennello legata allo schermo**, nelle Preferenze: ingrandendo la vista il tratto resta largo uguale sotto la penna. A tela intera è la stessa di sempre.
- **Interfaccia che sparisce mentre disegni**, dopo un tempo da scegliere. Torna poco dopo l'ultimo tratto, o subito toccando con un dito. La finestra di riferimento resta.
- **Dita sotto la penna sospesa**: due dita dell'altra mano cambiano la dimensione, allargandosi, o l'opacità, scorrendo. Dipende dal dispositivo: alcuni non sentono le dita quando la penna è vicina.
- **Attese** del tocco prolungato e delle forme automatiche regolabili.
- **Contorno del pennello** nel colore scelto e, volendo, visibile anche mentre si disegna.

### Problemi risolti
- In Ritaglia, il tasto Invio tagliava anche quando si era scelto di ridimensionare il disegno.
- Una misura non valida chiudeva il ritaglio e faceva perdere il riquadro.

## 0.6 - 2026-12-27

### Novità
- **Bordi bruciati** nei pennelli: lungo il bordo del tratto il colore si scurisce, o si accende, con la fusione che si sceglie. Pennello nuovo: “Lavis bruciato”.
- **Grana** dei pennelli con la sua fusione, un angolo e, se segue la punta, la rotazione con il tratto.
- **Rotondità** della punta legata alla pressione e all'inclinazione, in un verso o nell'altro, e casuale. Come i bordi bruciati e la grana, si legge anche dai pennelli `.brush` e `.brushset`; dai `.abr` si leggono la rotondità e la fusione Sovrapponi della grana.
- **Materiale del pennello**: sui modelli 3D un pennello può lasciare metallo e ruvidità suoi, con una grana a parte. Pennello nuovo: “Foglia d'oro”.
- **Autore e firma del pennello**: nome, data di creazione e firma, letti anche dai pennelli importati e scritti nei `.probrush`. Un **punto di ripristino** conserva il pennello com'è, per tornarci dopo averlo ritoccato.
- **Qualità del PDF**: Buona, Migliore o Massima (senza perdite). In CMYK resta sempre senza perdite.
- **Retinatura nelle GIF** da accendere o spegnere.
- **Pannello Colore staccabile**: una finestra da spostare, che resta aperta mentre si disegna.
- **Annulla continuo**: si regolano l'attesa prima che cominci e la velocità.
- **Aggancio** in Trasforma solo sotto una certa velocità di trascinamento.
- **Rumore** additivo, che schiarisce soltanto, e la forma “Cumuli”.

### Problemi risolti
- Annullando il primo tratto con un materiale restava un livello “Materiale” vuoto.
- Nel Rumore, “Creste” disegnava solchi: ora fa creste, e i solchi si chiamano “Cumuli”.

## 0.5 - 2026-12-26

### Novità
- **Colore secondario**: si sceglie nel pannello Colore, accanto al principale, e i due si scambiano con un tocco.
- **Colore che segue la penna**: premendo o inclinando, un pennello può cambiare tonalità, saturazione e luminosità, o passare al colore secondario. Il secondario può entrare anche a caso, a ogni timbro o a ogni tratto. Due pennelli nuovi per provarlo: “Due tinte” e “Matita bicolore”. Queste impostazioni si leggono anche dai pennelli `.brush`, `.brushset` e `.abr`.
- **Trasforma** si aggancia ai bordi e ai centri della tela e degli altri livelli, spostando e ridimensionando, con righe che mostrano l'allineamento. La distanza si regola, e gli scatti di 15° nella rotazione si accendono a parte.
- **Istogramma** nelle Curve, dei tre canali insieme o di uno solo.
- **Rumore** a colori, con ottave e turbolenza regolabili.
- **Velo della selezione**: si sceglie quanto si vede fuori dalla parte selezionata, dalla barra della selezione o dalle preferenze.

### Problemi risolti
- Con i pennelli che cambiano colore a ogni tratto, la punta del tratto poteva mostrare per un attimo un altro colore.
- Il contorno della selezione mancava su alcuni lati.

## 0.4 - 2026-12-26

### Novità
- **Curva di pressione** della penna da modellare per punti, con un foglietto per provarla; il cursore di sensibilità resta per le regolazioni veloci.
- **Più disegni insieme**: dalla selezione della galleria si condividono o si salvano in PNG, JPEG, PSD, OpenRaster, TIFF e PDF, oppure in un solo PDF. I modelli 3D escono in GLB.
- **Mappa sfumatura personale**: fino a dieci colori da spostare sulla striscia, con sfumature da salvare.
- **Più menu rapidi**, fino a dodici, con un nome; si cambia dal menu stesso o con l'azione “Menu rapido successivo”.
- **Tratto assistito per livello**: guide e simmetria si accendono e si spengono su ogni livello.
- **Tavolozza dalla fotocamera**: uno scatto diventa una tavolozza.
- **Fluidifica**: Distorsione rende la spinta irregolare, Inerzia la fa continuare dopo aver alzato la penna.
- **Altera** con griglia 3 × 3, 5 × 5 o 7 × 7.
- **Texture separate** dei modelli 3D: per ogni parte colore, metallo, ruvidità e, se ci sono, rilievo e ombre.
- **HEVC** per video e time-lapse, dove il dispositivo lo permette.

### Problemi risolti
- Le impostazioni della schermata iniziale e il riquadro delle novità comparivano di colpo: ora hanno la stessa animazione dei pannelli.
- In Altera i punti della griglia stanno sul disegno, e spostarne uno muove solo le caselle vicine.
- Nelle curve le maniglie agli angoli si vedevano a metà.
- Il tasto Indietro durante un'esportazione lunga chiudeva l'app: ora la interrompe.

## 0.3 - 2026-12-26

### Novità
- **Galleria**: tenere premuto un disegno lo seleziona, il menu resta nei tre puntini; anteprima a tutto schermo con zoom; logo e versione in alto a sinistra.
- **Apri con e Condividi**: immagini, PSD, PDF, video, modelli 3D, pennelli e tavolozze arrivano dalle altre app, nel disegno aperto o in uno nuovo.
- **Foto** scattate direttamente su un livello.
- **Misure memorizzate** sulla barra laterale, per ogni pennello, e **formati di tela** da salvare con un nome.
- **Testo** sottolineato, solo contorno, verticale e giustificato.
- **Ricolora**: un tocco cambia colore a una zona o a tutte quelle dello stesso colore.
- **Fluidifica**: nuovi modi Cristalli e Bordo.
- **Esportazione**: livelli come PNG separati, video WebM con sfondo trasparente, qualità regolabile per i video e per la registrazione del time-lapse (fino a 4K).
- **Firma** da inserire in un livello e **autore** scritto nelle informazioni di PNG, JPEG, TIFF e PDF.
- **Schermo esterno**: la tela intera, senza menu, su un monitor o una TV.
- **Widget** con l'ultimo disegno, per riaprirlo con un tocco.

### Problemi risolti
- Le impostazioni della schermata iniziale si chiudono anche toccando fuori dal riquadro.
- Scrivendo in fretta un testo su una tela grande il disegno restava indietro, e il campo poteva tornare a un testo vecchio.

## 0.2 - 2026-12-26

### Novità
- **Assistente pagine** per fumetti e quaderni: ogni livello o gruppo è una pagina, con una pagina fissa sotto o sopra a tutte. Si esporta in un PDF di più pagine (anche CMYK) o in un archivio di PNG, e si importano i PDF.
- **Video nell'animazione**: scegli il pezzo, i fotogrammi al secondo e se metterli nel disegno aperto o in uno nuovo.
- **Modelli 3D animati**: le animazioni di glTF, GLB e USDZ (nodi, scheletri, forme) si riproducono e si possono fermare per dipingere in posa; anche i modelli fermi si muovono con giri e oscillazioni. Si esporta in MP4, GIF o PNG animato.
- **Luci e ambienti 3D**: fino a sei luci regolabili per posizione, colore e intensità, disposizioni pronte e otto ambienti.
- **Una texture per ogni parte** di un modello, ognuna con i suoi livelli; le parti si possono nascondere.
- **Trascinamento tra app**: file da lasciare nella galleria o in un disegno; disegni, livelli e formati da portare fuori.
- I modelli USDZ con più versioni chiedono quale aprire; rilievo e ombre dei materiali si vedono e si riesportano.
- Riquadro con le novità al primo avvio dopo un aggiornamento, sempre disponibile dalle informazioni.

### Problemi risolti
- I modelli USDZ con materiali MaterialX si aprivano senza colori.
- L'icona delle impostazioni sembrava un sole: ora è un ingranaggio.
- Le immagini importate si dividono in riquadri molto più in fretta.

## 0.1 - 2026-12-26

Prima versione di prova.

### Novità
- **Disegno**: 41 pennelli modificabili, pennelli doppi, sfumino, gomma, stabilizzazione, forme automatiche ritoccabili, pressione e inclinazione della penna, il palmo non lascia segni.
- **Livelli**: gruppi, maschere, ritaglio, metodi di fusione, livelli privati e bloccati, trascinamento tra disegni.
- **Selezioni, trasformazioni, testo** modificabile e **regolazioni**, anche a pennellate: curve, sfocature, fluidifica, clona e altre.
- **Colore**: disco, valori, armonie, tavolozze, sRGB, Display P3 e CMYK con profili ICC, 8 o 16 bit per canale.
- **Animazione e time-lapse**, esportati come video, GIF o PNG animato.
- **Modelli 3D** (OBJ, glTF, GLB, USDZ): si dipingono colore, metallo e ruvidità direttamente sulla superficie, si usano selezioni, testo e trasformazioni e si guardano nella stanza in realtà aumentata.
- **Importa** pennelli `.brush`, `.brushset` e `.abr`, tavolozze, caratteri, PSD e OpenRaster.
- Gesti, menu rapido e scorciatoie da tastiera personalizzabili.
