# ProDraw

App di disegno per Android con penna e dita (Kotlin + Jetpack Compose, motore grafico proprio in OpenGL ES 3.0, minSdk 29 / Android 10).

La versione 0.16 è una versione di prova: tieni una copia dei disegni importanti esportandoli.

## Installare
Scarica l'APK dall'ultima [release](https://github.com/EMs1-Dev/ProDraw/releases) e aprilo sul dispositivo. Android chiede di consentire l'installazione da questa origine.

Gli aggiornamenti si installano sopra la versione precedente senza perdere i disegni.

## Cosa fa
- Pennelli modificabili, in più librerie e raccolte da riordinare e condividere intere, con punte e grane da cercare per nome, con un cestino da cui recuperarli, autore con foto, firma e punto di ripristino; pressione (con una curva da modellare) e inclinazione della penna, regolabili per ogni effetto, anteprima della punta sotto la penna sospesa, esclusione del palmo, forme automatiche
- Colore bagnato che si mescola, si trascina e si scioglie sulla tela; texture dei pennelli da una foto, ripetute senza giunte, che stanno ferme sulla carta o si trascinano con la punta
- Un pennello si prova sulla tela, o a colori sul foglio di prova, mentre lo si modifica; tavolozze con i nomi dei colori, da riordinare trascinando
- Due colori, principale e secondario, che il pennello può mescolare con la pressione e l'inclinazione
- Ritaglio con rotazione e proporzioni bloccate; dimensione del pennello legata alla tela o allo schermo; interfaccia che sparisce mentre si disegna
- Livelli con gruppi, maschere, ritaglio e fusioni; selezioni; trasformazioni con misure e angolo scritti a numeri, passi da annullare anche dopo e allineamento agli altri livelli; testo, regolazioni
- sRGB, Display P3 e CMYK, 8 o 16 bit per canale
- Animazione (anche da un video), pagine per fumetti e quaderni, time-lapse, guide e simmetria
- Pittura su modelli 3D parte per parte (colore, metallo, ruvidità), con luci, ambienti, animazioni e realtà aumentata
- Trascinamento di file da e verso altre app, “Apri con” e “Condividi”, foto dalla fotocamera
- Esportazione di più disegni insieme dalla galleria, anche in un solo PDF
- Accessibilità: comandi a un dito, lettura dello schermo, contrasto alto, testi ingranditi, nomi dei colori, suoni, filtro per la mano che trema e tocco tollerante
- Firma e autore, tela su uno schermo esterno, widget con l'ultimo disegno

| | Importa | Esporta |
|---|---|---|
| Immagini | PNG, JPEG, WebP e gli altri formati di Android, PSD, OpenRaster | PNG, JPEG, TIFF, PDF, PSD, OpenRaster, un PNG per livello |
| Pagine | PDF | PDF di più pagine, archivio di PNG |
| Movimento | MP4 e gli altri video di Android | MP4 (H.264 o HEVC), WebM trasparente, GIF, PNG animato, sequenza di PNG |
| Modelli 3D | OBJ, STL, glTF, GLB, USDZ, USD | GLB, USDZ, OBJ, texture in PNG |
| Pennelli | `.brush`, `.brushset`, `.abr`, `.probrush`, immagini | `.probrush` |
| Tavolozze | `.swatches`, `.ase`, `.aco`, `.gpl`, immagini, fotocamera | `.ase` |

## Ricompilare
Servono un JDK 17 o successivo e l'SDK di Android.

    ./gradlew assembleDebug

L'APK finisce in `app/build/outputs/apk/debug/app-debug.apk`. I test sul computer si lanciano con `./gradlew testDebugUnitTest`, quelli su un dispositivo collegato con `./gradlew connectedDebugAndroidTest`.

`build.sh` è una scorciatoia che usa gli strumenti di un'altra cartella del mio computer, se ci sono.

## Struttura
In `app/src/main/java/com/enricomika/prodraw`:
- `engine/` – motore: livelli, tratti, regolazioni, cronologia (`Engine.kt`), shader (`Shaders.kt`), documento immutabile (`Doc.kt`), modelli 3D (`Mesh.kt`, `Solid.kt`, `Rig.kt` per le animazioni, `Scene.kt` per luci e ambienti), colore e profili (`Color.kt`)
- `brush/` – parametri dei pennelli e pennelli di serie
- `input/` – penna, dita, gesti, forme, trasformazioni e allineamenti
- `io/` – archivio dei disegni, importazione ed esportazione (`Psd.kt`, `Abr.kt`, `Models.kt`, `Usd.kt`, `Film.kt` per video e PDF, `Export.kt`, `WebM.kt`, `Lapse.kt`), texture ripetibili (`Seamless.kt`), firma e autore (`Signature.kt`), profili ICC (`Profiles.kt`)
- `ui/` – interfaccia
- `WhatsNew.kt` – le novità mostrate dopo un aggiornamento
- `Editor.kt` – stato dell'editor e azioni
- `ArActivity.kt` – realtà aumentata
- `Projector.kt` – tela su uno schermo esterno
- `LastWidget.kt` – widget con l'ultimo disegno

## Pubblicare una versione
1. Aggiorna `versionCode` e `versionName` in `app/build.gradle.kts`.
2. Aggiungi la sezione `## <versione> - <data>` in `CHANGELOG.md`: diventa il testo della release su GitHub. Aggiorna anche `WhatsNew.kt`: un test controlla che corrispondano.
3. Fai il push del tag `v<versione>`: GitHub Actions esegue i test, compila l'APK firmato e pubblica la release.

Servono i secret `RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS` e `RELEASE_KEY_PASSWORD`.

## Licenza
Copyright © 2026 EMs1-Dev

ProDraw è software libero: puoi usarlo, modificarlo e ridistribuirlo secondo i termini della [GNU General Public License, versione 3](LICENSE). Chi ne distribuisce una versione modificata deve pubblicarne il codice con la stessa licenza. Il programma è fornito senza alcuna garanzia.

Permesso aggiuntivo ai sensi della sezione 7 della GPL 3: puoi combinare ProDraw con l'SDK di ARCore di Google e distribuire il risultato, anche se quell'SDK non è coperto dalla GPL.

Componenti di terzi:
- AndroidX, Jetpack Compose e le librerie di Kotlin: licenza Apache 2.0;
- profilo di stampa CMYK incluso (`app/src/main/assets/icc`): [Compact ICC Profiles](https://github.com/saucecontrol/Compact-ICC-Profiles), pubblico dominio (CC0);
- SDK di ARCore, © Google LLC, con i [suoi termini](https://developers.google.com/ar/develop/terms). La realtà aumentata usa [Google Play Services per AR](https://play.google.com/store/apps/details?id=com.google.ar.core), forniti da Google e regolati dalle [norme sulla privacy di Google](https://policies.google.com/privacy).

ProDraw è un progetto indipendente, non collegato ai produttori dei programmi di cui legge i file.
