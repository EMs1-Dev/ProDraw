package com.enricomika.prodraw.brush

import com.enricomika.prodraw.tr
import com.enricomika.prodraw.engine.Tool
import kotlin.math.pow

/** Gruppi dell'editor pennelli. */
enum class Group(val raw: String) {
    STROKE("Tracciato"), STABLE("Stabilizzazione"), TAPER("Estremità"), SHAPE("Forma"), GRAIN("Grana"),
    RENDER("Resa"), WET("Colore bagnato"), COLOR("Variazione colore"), DYNAMICS("Dinamica"), PEN("Penna"), DUAL("Doppio"), MATTER("Materiale 3D"), PROPS("Proprietà"), ABOUT("Informazioni");
    val label get() = tr(raw) }

/** Ogni parametro si descrive da solo: l'editor e il salvataggio si generano da questa tabella. */
enum class P(val group: Group, val raw: String, val min: Float, val max: Float, val def: Float, val toggle: Boolean = false) {
    SPACING(Group.STROKE, "Spaziatura", .01f, 2f, .08f),
    JITTER(Group.STROKE, "Dispersione laterale", 0f, 15f, 0f),
    JITTER_LINEAR(Group.STROKE, "Dispersione lineare", 0f, 3f, 0f),
    SPACING_J(Group.STROKE, "Spaziatura casuale", 0f, 1f, 0f),
    FADE(Group.STROKE, "Esaurimento", 0f, 1f, 0f),

    STREAMLINE(Group.STABLE, "Tratto fluido", 0f, 1f, .2f),
    STABILIZE(Group.STABLE, "Media dei punti", 0f, 1f, 0f),
    /** Toglie i tremolii guardando un pezzo di percorso, non un intervallo di tempo: vale lo stesso a ogni velocità. */
    MOTION(Group.STABLE, "Filtro del movimento", 0f, 1f, 0f),
    /** Quanto di ciò che il filtro ha tolto torna nel tratto. */
    MOTION_EXPR(Group.STABLE, "Espressione", 0f, 1f, 0f),
    /** La pressione arriva a poco a poco, invece di seguire subito la mano. */
    PRESS_EASE(Group.STABLE, "Pressione graduale", 0f, 1f, 0f),

    TAPER_IN(Group.TAPER, "Inizio", 0f, 1f, 0f),
    TAPER_OUT(Group.TAPER, "Fine", 0f, 1f, 0f),
    /** Le due estremità sono sempre lunghe uguali: muovendone una si muove anche l'altra. Vedi [Brush.tied]. */
    TAPER_LINK(Group.TAPER, "Inizio e fine insieme", 0f, 1f, 0f, true),
    TAPER_SIZE(Group.TAPER, "Dimensione in punta", 0f, 1f, 0f),
    TAPER_OPACITY(Group.TAPER, "Dissolvenza in punta", 0f, 1f, 0f),
    /** Da una punta lunga e sottile a una corta e piena. */
    TAPER_TIP(Group.TAPER, "Punta tozza", 0f, 1f, .5f),
    /** In punta è come premere sempre meno: segue tutto ciò che il pennello lega alla pressione. */
    TAPER_PRESS(Group.TAPER, "Pressione in punta", 0f, 1f, 0f),
    /** La punta finale si assottiglia già mentre si disegna, non solo alzando la penna. */
    TAPER_LIVE(Group.TAPER, "Fine visibile mentre disegni", 0f, 1f, 0f, true),
    // Con il dito la pressione non c'è: di solito serve un'estremità più lunga. Vedi [Brush.forFinger].
    TOUCH_TAPER(Group.TAPER, "Diverse per il dito", 0f, 1f, 0f, true),
    TOUCH_IN(Group.TAPER, "Inizio con il dito", 0f, 1f, .2f),
    TOUCH_OUT(Group.TAPER, "Fine con il dito", 0f, 1f, .2f),
    TOUCH_LINK(Group.TAPER, "Inizio e fine insieme con il dito", 0f, 1f, 0f, true),
    TOUCH_SIZE(Group.TAPER, "Dimensione in punta con il dito", 0f, 1f, 0f),
    TOUCH_OPACITY(Group.TAPER, "Dissolvenza in punta con il dito", 0f, 1f, 0f),
    TOUCH_TIP(Group.TAPER, "Punta tozza con il dito", 0f, 1f, .5f),
    TOUCH_PRESS(Group.TAPER, "Pressione in punta con il dito", 0f, 1f, 0f),

    HARDNESS(Group.SHAPE, "Durezza (punta tonda)", 0f, 1f, 1f),
    ROUNDNESS(Group.SHAPE, "Rotondità", .05f, 1f, 1f),
    ANGLE(Group.SHAPE, "Angolo", -180f, 180f, 0f),
    /** Quanto la punta gira con il tratto: a metà ne fa mezzo giro ogni giro, sotto lo zero gira al contrario. */
    FOLLOW(Group.SHAPE, "Segui il tratto", -1f, 1f, 0f),
    AZIMUTH(Group.SHAPE, "Segui l'orientamento della penna", 0f, 1f, 0f, true),
    /** La punta resta dritta per chi guarda, anche girando la tela. */
    ORIENT(Group.SHAPE, "Dritta rispetto allo schermo", 0f, 1f, 0f, true),
    SCATTER(Group.SHAPE, "Rotazione casuale", 0f, 1f, 0f),
    /** Ogni tratto comincia con la punta girata a caso, e la tiene così fino in fondo. */
    SPIN_S(Group.SHAPE, "Girata a caso a ogni tratto", 0f, 1f, 0f, true),
    COUNT(Group.SHAPE, "Timbri per punto", 1f, 16f, 1f),
    /** Al 50% dieci timbri diventano da cinque a dieci. */
    COUNT_J(Group.SHAPE, "Numero di timbri casuale", 0f, 1f, 0f),
    FLIP(Group.SHAPE, "Specchia a caso in orizzontale", 0f, 1f, 0f, true),
    FLIP_Y(Group.SHAPE, "Specchia a caso in verticale", 0f, 1f, 0f, true),
    /** Come si legge l'immagine della punta quando il timbro è più piccolo o più grande di lei: vedi [tipFilters]. */
    SHAPE_FILTER(Group.SHAPE, "Filtro della punta", 0f, 2f, 0f),

    GRAIN_DEPTH(Group.GRAIN, "Profondità", 0f, 1f, 0f),
    /** Fin dove la profondità può scendere, per caso o premendo: 1 = non scende. */
    GRAIN_MIN(Group.GRAIN, "Profondità minima", 0f, 1f, 0f),
    GRAIN_J(Group.GRAIN, "Profondità casuale", 0f, 1f, 0f),
    GRAIN_SCALE(Group.GRAIN, "Scala", .1f, 4f, 1f),
    /** A metà cursore la scala è quella scelta; più in là la trama cresce con il pennello, più in qua si stringe. */
    GRAIN_ZOOM(Group.GRAIN, "Cresce con la dimensione", 0f, 1f, 0f),
    GRAIN_CONTRAST(Group.GRAIN, "Contrasto", .2f, 5f, 1f),
    GRAIN_BRIGHT(Group.GRAIN, "Luminosità", -1f, 1f, 0f),
    /** Numero di una fusione dei livelli: come la grana agisce sulla punta. */
    GRAIN_BLEND(Group.GRAIN, "Fusione della grana", 1f, 21f, 1f),
    GRAIN_ANGLE(Group.GRAIN, "Angolo della grana", -180f, 180f, 0f),
    GRAIN_MOVING(Group.GRAIN, "La grana segue la punta", 0f, 1f, 0f, true),
    /** Da dove parte la grana che segue la punta: vedi [grainStarts]. */
    GRAIN_START(Group.GRAIN, "Posizione della grana", 0f, 2f, 0f),
    /** Se non cambia a ogni timbro: 1 = la punta se la porta dietro, 0 = ci passa sopra come sulla carta. */
    GRAIN_FOLLOW(Group.GRAIN, "Quanto segue la punta", 0f, 1f, 1f),
    /** Solo se la grana segue la punta: sotto lo zero gira al contrario. */
    GRAIN_TURN(Group.GRAIN, "Rotazione con il tratto", -1f, 1f, 0f),

    /** Sui modelli: acceso, la grana sta ferma davanti a chi guarda e cambia girando il modello; spento, è stesa sulla superficie e si ripete uguale. */
    GRAIN_CAMERA(Group.GRAIN, "Sui modelli 3D segue la vista", 0f, 1f, 1f, true),
    GRAIN_FILTER(Group.GRAIN, "Filtro della grana", 0f, 2f, 0f),

    FLOW(Group.RENDER, "Flusso", .01f, 1f, 1f),
    GLAZE(Group.RENDER, "Velatura uniforme", 0f, 1f, 0f, true),
    WET_EDGE(Group.RENDER, "Bordi bagnati", 0f, 1f, 0f),
    BURN(Group.RENDER, "Bordi bruciati", 0f, 1f, 0f),
    /** Con quale fusione il colore si scurisce, o si accende, su se stesso lungo il bordo. */
    BURN_MODE(Group.RENDER, "Fusione dei bordi bruciati", 1f, 21f, 1f),
    /** Numero di una fusione dei livelli: come il tratto si unisce a ciò che c'è già sul livello. */
    BLEND(Group.RENDER, "Fusione del tratto", 0f, 26f, 0f),
    /** Sopra la soglia il tratto è pieno, sotto non c'è: bordi netti, senza mezze tinte. */
    CUT(Group.RENDER, "Soglia di trasparenza", 0f, 1f, 0f),
    /** I colori si mescolano come luci, non come numeri: le sfumature tra tinte lontane non si spengono. */
    LUMI(Group.RENDER, "Mescola per luminosità", 0f, 1f, 0f, true),

    WET(Group.WET, "Mescola con la tela", 0f, 1f, 0f, true),
    DILUTION(Group.WET, "Diluizione", 0f, 1f, .5f),
    PULL(Group.WET, "Trascinamento", 0f, 1f, .7f),
    CHARGE(Group.WET, "Carica di colore", 0f, 1f, 1f),
    ATTACK(Group.WET, "Attacco", 0f, 1f, 1f),
    GRADE(Group.WET, "Grado", 0f, 1f, 0f),
    BLUR(Group.WET, "Sfocatura", 0f, 1f, 0f),
    BLUR_J(Group.WET, "Sfocatura casuale", 0f, 1f, 0f),
    WET_J(Group.WET, "Bagnato casuale", 0f, 1f, 0f),

    HUE_J(Group.COLOR, "Tonalità (per timbro)", 0f, 1f, 0f),
    SAT_J(Group.COLOR, "Saturazione (per timbro)", 0f, 1f, 0f),
    VAL_J(Group.COLOR, "Luminosità (per timbro)", 0f, 1f, 0f),
    /** A differenza della luminosità, che va in entrambi i versi, questi vanno verso il bianco o verso il nero e basta. */
    LIGHT_J(Group.COLOR, "Solo più chiaro (per timbro)", 0f, 1f, 0f),
    DARK_J(Group.COLOR, "Solo più scuro (per timbro)", 0f, 1f, 0f),
    /** Quanto del colore secondario entra a caso nel timbro. */
    SEC_J(Group.COLOR, "Colore secondario (per timbro)", 0f, 1f, 0f),
    HUE_S(Group.COLOR, "Tonalità (per tratto)", 0f, 1f, 0f),
    SAT_S(Group.COLOR, "Saturazione (per tratto)", 0f, 1f, 0f),
    VAL_S(Group.COLOR, "Luminosità (per tratto)", 0f, 1f, 0f),
    LIGHT_S(Group.COLOR, "Solo più chiaro (per tratto)", 0f, 1f, 0f),
    DARK_S(Group.COLOR, "Solo più scuro (per tratto)", 0f, 1f, 0f),
    SEC_S(Group.COLOR, "Colore secondario (per tratto)", 0f, 1f, 0f),
    // Premendo o inclinando del tutto la tonalità gira di mezzo cerchio. Verso il secondario, sotto lo zero si parte da lui e si arriva al principale.
    PRESS_HUE(Group.COLOR, "Pressione → tonalità", -1f, 1f, 0f),
    PRESS_SAT(Group.COLOR, "Pressione → saturazione", -1f, 1f, 0f),
    PRESS_VAL(Group.COLOR, "Pressione → luminosità", -1f, 1f, 0f),
    PRESS_SEC(Group.COLOR, "Pressione → colore secondario", -1f, 1f, 0f),
    TILT_HUE(Group.COLOR, "Inclinazione → tonalità", -1f, 1f, 0f),
    TILT_SAT(Group.COLOR, "Inclinazione → saturazione", -1f, 1f, 0f),
    TILT_VAL(Group.COLOR, "Inclinazione → luminosità", -1f, 1f, 0f),
    TILT_SEC(Group.COLOR, "Inclinazione → colore secondario", 0f, 1f, 0f),

    SPEED_SIZE(Group.DYNAMICS, "Velocità → dimensione", -1f, 1f, 0f),
    SPEED_FLOW(Group.DYNAMICS, "Velocità → flusso", -1f, 1f, 0f),
    /** Sopra lo zero andando in fretta i timbri si allontanano, sotto si avvicinano. */
    SPEED_SPACING(Group.DYNAMICS, "Velocità → spaziatura", -1f, 1f, 0f),
    SIZE_J(Group.DYNAMICS, "Dimensione casuale", 0f, 1f, 0f),
    FLOW_J(Group.DYNAMICS, "Flusso casuale", 0f, 1f, 0f),
    ROUND_J(Group.DYNAMICS, "Rotondità casuale", 0f, 1f, 0f),
    /** Come [ROUND_J], ma a stringersi è la larghezza. */
    ROUND_W(Group.DYNAMICS, "Larghezza casuale", 0f, 1f, 0f),

    PRESS_SIZE(Group.PEN, "Pressione → dimensione", 0f, 1f, 0f),
    PRESS_OPACITY(Group.PEN, "Pressione → opacità", 0f, 1f, 0f),
    /** A differenza dell'opacità tiene conto di quanti timbri si sovrappongono: a metà pressione il tratto copre a metà. */
    PRESS_FLOW(Group.PEN, "Pressione → flusso", 0f, 1f, 0f),
    /** Premendo il colore entra anche dove la grana lo fermava. */
    PRESS_BLEED(Group.PEN, "Pressione → riempie la grana", 0f, 1f, 0f),
    PRESS_CURVE(Group.PEN, "Curva di pressione comune", .3f, 3f, 1f),
    /** In gradi dalla verticale: sotto questo angolo la penna conta come dritta. */
    TILT_FROM(Group.PEN, "Inclinazione: comincia da", 0f, 60f, 28.64789f),
    TILT_SIZE(Group.PEN, "Inclinazione → dimensione", 0f, 5f, 0f),
    TILT_OPACITY(Group.PEN, "Inclinazione → trasparenza", 0f, 1f, 0f),
    /** Inclinando il timbro si sfuma verso il bordo, come la mina usata di piatto. */
    TILT_GRADE(Group.PEN, "Inclinazione → gradazione", 0f, 1f, 0f),
    /** Di quanto la trama si allarga insieme al timbro inclinato; a zero resta della sua misura. */
    TILT_GRAIN(Group.PEN, "Inclinazione → la grana cresce", 0f, 1f, 0f),
    TILT_FLOW(Group.PEN, "Inclinazione → meno flusso", 0f, 1f, 0f),
    TILT_BLEED(Group.PEN, "Inclinazione → riempie la grana", 0f, 1f, 0f),
    /** Sopra lo zero premendo la punta si schiaccia; sotto è schiacciata a mano leggera e premendo si apre. */
    PRESS_ROUND(Group.PEN, "Pressione → schiacciamento", -1f, 1f, 0f),
    TILT_ROUND(Group.PEN, "Inclinazione → schiacciamento", 0f, 1f, 0f),

    /** Come si combina la seconda punta: vedi [Brush.dual]. */
    DUAL_MODE(Group.DUAL, "Combinazione", 1f, 31f, 1f),
    DUAL_SIZE(Group.DUAL, "Dimensione della seconda punta", .1f, 3f, 1f),
    /** Acceso, la seconda punta è larga [DUAL_OWN] pixel, qualunque sia la dimensione della prima. */
    DUAL_FREE(Group.DUAL, "Dimensioni indipendenti", 0f, 1f, 0f, true),
    DUAL_OWN(Group.DUAL, "Dimensione della seconda punta (px)", 1f, 2000f, 40f),

    // Sui modelli 3D: il tratto lascia anche questo materiale. La grana lo toglie dove è scura.
    MATTER(Group.MATTER, "Dipingi anche il materiale", 0f, 1f, 0f, true),
    METAL(Group.MATTER, "Metallo", 0f, 1f, 1f),
    METAL_GRAIN(Group.MATTER, "Grana nel metallo", 0f, 1f, 0f),
    ROUGH(Group.MATTER, "Ruvidità", 0f, 1f, .3f),
    ROUGH_GRAIN(Group.MATTER, "Grana nella ruvidità", 0f, 1f, 0f),
    MATTER_SCALE(Group.MATTER, "Scala della grana", .1f, 4f, 1f),
    /** La ruvidità ha una grana e una scala sue: [Brush.burr]. */
    MATTER_SPLIT(Group.MATTER, "Grane separate per metallo e ruvidità", 0f, 1f, 0f, true),
    ROUGH_SCALE(Group.MATTER, "Scala della grana nella ruvidità", .1f, 4f, 1f),

    MIN_SIZE(Group.PROPS, "Dimensione minima (px)", .5f, 500f, 1f),
    MAX_SIZE(Group.PROPS, "Dimensione massima (px)", 4f, 2000f, 100f),
    // Tra questi due va il cursore dell'opacità.
    MIN_ALPHA(Group.PROPS, "Opacità minima", 0f, 1f, 0f),
    MAX_ALPHA(Group.PROPS, "Opacità massima", 0f, 1f, 1f),
    /** Usato come sfumino, quanto lontano porta il colore. */
    SMEAR(Group.PROPS, "Forza dello sfumino", 0f, 1f, 1f),
    STAMP(Group.PROPS, "Anteprima con un timbro solo", 0f, 1f, 0f, true),
    /** 0 = la sceglie l'app. */
    SHOW(Group.PROPS, "Dimensione nell'anteprima", 0f, 1f, 0f),
    // La pressione dell'anteprima va dalla minima alla massima.
    SHOW_LOW(Group.PROPS, "Pressione minima nell'anteprima", 0f, 1f, 0f),
    SHOW_HIGH(Group.PROPS, "Pressione massima nell'anteprima", 0f, 1f, 1f),
    SHOW_TILT(Group.PROPS, "Inclinazione nell'anteprima", 0f, 70f, 0f),
    SHOW_TURN(Group.PROPS, "Orientamento della penna nell'anteprima", -180f, 180f, 0f),
    SHOW_WET(Group.PROPS, "Colore bagnato nell'anteprima", 0f, 1f, 1f, true),
    /** Il contorno sotto la penna: vedi [outlines]. */
    OUTLINE(Group.PROPS, "Contorno", 0f, 3f, 0f),;
    val label get() = tr(raw) }

data class Brush(
    val id: String,
    val name: String,
    val set: String,
    /** Nome della punta e della grana, "" per nessuna, "file:..." per un'immagine dell'utente. */
    val shape: String = "",
    val grain: String = "",
    val values: Map<P, Float> = emptyMap(),
    val custom: Boolean = false,
    /** Posizione iniziale dei cursori. */
    val size: Float = .2f,
    val opacity: Float = 1f,
    /** Seconda punta di un pennello doppio: corre insieme alla prima e ne cambia la copertura. */
    val dual: Brush? = null,
    /** Grana di metallo e ruvidità, con gli stessi nomi di [grain]. */
    val sheen: String = "",
    val author: String = "",
    /** Quando è nato, in millisecondi; 0 se non si sa. */
    val made: Long = 0,
    /** La firma di chi l'ha fatto: tratti (vedi io.Signature) oppure "file:..." per un'immagine. */
    val sign: String = "",
    /** Com'era quando si è creato il punto di ripristino. */
    val back: Brush? = null,
    /** La libreria in cui sta; vuoto per quella principale. */
    val shelf: String = "",
    /** La foto di chi l'ha fatto, "file:...". */
    val photo: String = "",
    /** Le curve proprie degli effetti in [bendable]: come ognuno risponde alla pressione, da 0 a 1. Chi non ne ha segue [P.PRESS_CURVE]. */
    val curves: Map<P, List<Pair<Float, Float>>> = emptyMap(),
    /** L'angolo, in gradi, da cui comincia ciascun effetto in [leaning]. Chi non ne ha uno suo segue [P.TILT_FROM]. */
    val leans: Map<P, Float> = emptyMap(),
    /** Quanto è graduale la pressione per ciascun effetto in [bendable]. Chi non ha un valore suo segue [P.PRESS_EASE]. */
    val eases: Map<P, Float> = emptyMap(),
    /** Da cosa dipende ciascun valore in [drivable]; chi manca è sempre uguale. */
    val drives: Map<P, Drive> = emptyMap(),
    /** Dove vanno i cursori, dimensione e opacità, scegliendolo come sfumino o come gomma: senza, è [size]. Per il pennello valgono sempre [size] e [opacity]. */
    val starts: Map<Tool, Pair<Float, Float>> = emptyMap(),
    /** La grana della sola ruvidità, se [P.MATTER_SPLIT] è acceso: allora [sheen] vale per il solo metallo. Vuota è quella del tratto. */
    val burr: String = "",
) {
    /** Le curve già calcolate, 256 valori ciascuna. */
    internal val bends: Map<P, FloatArray> by lazy { curves.mapValues { com.enricomika.prodraw.engine.Curve.eval(it.value) } }
    /** Dà all'effetto [p] una curva sua; nulla per tornare a quella comune. */
    fun bend(p: P, c: List<Pair<Float, Float>>?) = copy(curves = if (c == null) curves - p else curves + (p to c))
    /** Da dove si parte a modellare la curva di [p]: la sua, o quella comune. */
    fun handles(p: P) = curves[p] ?: this[P.PRESS_CURVE].let { g -> (if (g in .97f..1.03f) listOf(0f, .5f, 1f) else listOf(0f, .25f, .5f, .75f, 1f)).map { it to it.pow(g) } }
    /** Da che inclinazione comincia l'effetto [p]. */
    fun lean(p: P) = leans[p] ?: this[P.TILT_FROM]
    /** Dà all'effetto [p] un angolo suo; nullo per tornare a quello comune. */
    fun leanTo(p: P, v: Float?) = copy(leans = if (v == null) leans - p else leans + (p to v.coerceIn(P.TILT_FROM.min, P.TILT_FROM.max)))
    /** Con l'attacco pieno: è del colore, e lo sfumino non ne mette. */
    fun soaked() = if (this[P.ATTACK] < 1f || P.ATTACK in drives) with(P.ATTACK, 1f).driveBy(P.ATTACK, Drive.ALWAYS) else this
    /** Separa le grane di metallo e ruvidità, che partono uguali, o le riunisce. */
    fun split(on: Boolean) = if (on) copy(burr = sheen).with(P.ROUGH_SCALE, this[P.MATTER_SCALE]).with(P.MATTER_SPLIT, 1f) else copy(burr = "").with(P.MATTER_SPLIT, 0f)
    /** Quanto è graduale la pressione per l'effetto [p]. */
    fun ease(p: P) = eases[p] ?: this[P.PRESS_EASE]
    fun easeTo(p: P, v: Float?) = copy(eases = if (v == null) eases - p else eases + (p to v.coerceIn(0f, 1f)))
    fun drive(p: P) = drives[p] ?: Drive.ALWAYS
    fun driveBy(p: P, d: Drive) = copy(drives = if (d == Drive.ALWAYS) drives - p else drives + (p to d))
    /** Dimensione e opacità di partenza, come posizioni dei cursori, per lo strumento [t]. */
    fun start(t: Tool) = starts[t] ?: (size to if (t == Tool.ERASER) 1f else opacity)
    fun startAt(t: Tool, size: Float, opacity: Float): Brush { val s = size.coerceIn(0f, 1f); val o = opacity.coerceIn(.01f, 1f); return if (t == Tool.BRUSH) copy(size = s, opacity = o) else copy(starts = starts + (t to (s to o))) }
    /** Come [with], ma se le due estremità sono legate cambia anche l'altra; legandole diventano lunghe come la maggiore. */
    fun tied(p: P, v: Float): Brush { val (a, z, link) = ENDS.firstOrNull { p in it.toList() } ?: return with(p, v)
        return if (p == link) with(p, v).let { if (v > .5f) maxOf(this[a], this[z]).let { m -> it.with(a, m).with(z, m) } else it } else if (on(link)) with(a, v).with(z, v) else with(p, v) }
    /** Quanto è larga la seconda punta quando la prima è larga [d]. */
    fun secondWidth(d: Float) = if (on(P.DUAL_FREE)) this[P.DUAL_OWN] else d * this[P.DUAL_SIZE]
    /** Lega o slega le due punte, senza che si veda differenza quando la prima è larga [d]. */
    fun linked(on: Boolean, d: Float) = if (on) with(P.DUAL_FREE, 0f).with(P.DUAL_SIZE, (secondWidth(d) / d).coerceIn(P.DUAL_SIZE.min, P.DUAL_SIZE.max)) else with(P.DUAL_OWN, secondWidth(d).coerceIn(P.DUAL_OWN.min, P.DUAL_OWN.max)).with(P.DUAL_FREE, 1f)
    /** Lo stesso pennello su un foglio in cui tutto è [k] volte più grande: una misura che non dipende dalla prima punta va adattata a parte. */
    fun scaled(k: Float) = if (k == 1f || dual == null || !on(P.DUAL_FREE)) this else with(P.DUAL_OWN, this[P.DUAL_OWN] * k)
    /** Solo ciò che cambia il tratto. */
    val look get() = copy(id = "", name = "", set = "", author = "", made = 0, sign = "", back = null, shelf = "", photo = "")
    /** Le immagini che usa, con quelle della seconda punta e del punto di ripristino. */
    val files: List<String> get() = (listOf(shape, grain, sheen, burr, sign, photo) + dual?.files.orEmpty() + back?.files.orEmpty()).filter { it.startsWith("file:") }
    /** Metallo e ruvidità scritti come un colore, se il pennello li dipinge. */
    val finish: Int? get() = if (!on(P.MATTER)) null else (255 shl 24) or ((this[P.METAL] * 255 + .5f).toInt() shl 16) or ((this[P.ROUGH] * 255 + .5f).toInt() shl 8)
    /** Dove compare nell'elenco: i pennelli di serie ritoccati e copiati stanno tra i personali. */
    val category get() = if (custom && shelf.isEmpty() && set in Defaults.sets) MINE else set
    operator fun get(p: P) = values[p] ?: p.def
    fun on(p: P) = get(p) > .5f
    fun with(p: P, v: Float) = copy(values = values + (p to v))
    /** Lo stesso pennello usato con il dito, se ha estremità sue. */
    fun forFinger(): Brush = (if (!on(P.TOUCH_TAPER)) this else copy(values = values + TOUCH.map { (pen, finger) -> pen to this[finger] })).let { b -> b.dual?.let { b.copy(dual = it.forFinger()) } ?: b }
    /** Usa anche il colore secondario? */
    val twoTone get() = SECOND.any { kotlin.math.abs(this[it]) > .004f }
    /** Il colore cambia lungo il tratto, o da un tratto all'altro? */
    val lively get() = TINTS.any { this[it] != 0f }
    /** Diametro in pixel per una posizione 0..1 del cursore; progressione quadratica per i tratti sottili. */
    fun diameter(s: Float) = this[P.MIN_SIZE] + (this[P.MAX_SIZE] - this[P.MIN_SIZE]).coerceAtLeast(0f) * s * s
    /** Opacità per una posizione 0..1 del cursore. */
    fun alpha(s: Float) = this[P.MIN_ALPHA] + (this[P.MAX_ALPHA] - this[P.MIN_ALPHA]).coerceAtLeast(0f) * s
    /** Lo stesso pennello usato largo [d]: la grana che cresce con lui prende la sua scala. */
    fun grown(d: Float) = this[P.GRAIN_ZOOM].let { z -> if (z <= 0f) this else with(P.GRAIN_SCALE, (this[P.GRAIN_SCALE] * (1f + (d / diameter(.5f) - 1f) * z)).coerceIn(.02f, 40f)) }
    /** Dove va il cursore perché il pennello sia largo [d]. */
    fun sizeFor(d: Float) = (this[P.MAX_SIZE] - this[P.MIN_SIZE]).let { if (it <= 0f) 0f else kotlin.math.sqrt(((d - this[P.MIN_SIZE]) / it).coerceIn(0f, 1f)) }
}

/** Gli effetti della pressione che possono avere una curva propria. */
val bendable = listOf(P.PRESS_SIZE, P.PRESS_OPACITY, P.PRESS_FLOW, P.PRESS_BLEED, P.PRESS_ROUND, P.PRESS_HUE, P.PRESS_SAT, P.PRESS_VAL, P.PRESS_SEC)
/** Gli effetti dell'inclinazione che possono cominciare da un angolo proprio. */
val leaning = listOf(P.TILT_SIZE, P.TILT_OPACITY, P.TILT_GRADE, P.TILT_FLOW, P.TILT_BLEED, P.TILT_ROUND, P.TILT_HUE, P.TILT_SAT, P.TILT_VAL, P.TILT_SEC)

/** I valori che possono dipendere dalla penna, quasi tutti casuali. */
val drivable = listOf(P.JITTER, P.JITTER_LINEAR, P.SPACING_J, P.SCATTER, P.COUNT, P.COUNT_J, P.GRAIN_DEPTH, P.GRAIN_J, P.ATTACK, P.BLUR_J, P.WET_J, P.HUE_J, P.SAT_J, P.VAL_J, P.LIGHT_J, P.DARK_J, P.SEC_J, P.SIZE_J, P.FLOW_J, P.ROUND_J, P.ROUND_W)
/** Da cosa dipende un valore: per intero sempre, o quanto si preme, o quanto è leggera la mano, o quanto è inclinata la penna. */
enum class Drive(val raw: String) { ALWAYS("Sempre"), PRESS("Premendo"), LIGHT("A mano leggera"), TILT("Inclinando");
    val label get() = tr(raw) }
private val ENDS = listOf(Triple(P.TAPER_IN, P.TAPER_OUT, P.TAPER_LINK), Triple(P.TOUCH_IN, P.TOUCH_OUT, P.TOUCH_LINK))

/** Una resa pronta: come il colore si deposita dentro un tratto. [of] dà i valori adatti al pennello. */
class Render(private val raw: String, private val hint: String, val of: (Brush) -> Map<P, Float>) { val name get() = tr(raw); val note get() = tr(hint); fun on(b: Brush) = of(b).all { (p, v) -> kotlin.math.abs(b[p] - v) < .004f }; fun put(b: Brush) = b.copy(values = b.values + of(b)) }
private fun veil(f: Float) = mapOf(P.WET to 0f, P.GLAZE to 1f, P.FLOW to f)
/** Il flusso per cui una passata sola copre [f]: dipende da quanto sono fitti i timbri. */
private fun coat(f: Float) = { b: Brush -> mapOf(P.WET to 0f, P.GLAZE to 0f, P.FLOW to com.enricomika.prodraw.engine.StrokeBuilder.thin(f, b[P.SPACING]).coerceIn(P.FLOW.min, 1f)) }
private fun paste(dilution: Float, pull: Float, charge: Float, attack: Float) = mapOf(P.WET to 1f, P.DILUTION to dilution, P.PULL to pull, P.CHARGE to charge, P.ATTACK to attack)
val renders = listOf(
    Render("Velo leggero", "Trasparente e uniforme: ripassando nello stesso tratto non si scurisce.") { veil(.3f) },
    Render("Velo medio", "A metà tra trasparente e coprente, sempre uniforme.") { veil(.6f) },
    Render("Velo pieno", "Copre del tutto e i timbri non si sommano: la trama resta pulita.") { veil(1f) },
    Render("A strati", "Una passata copre a metà; ripassando, anche senza staccare la penna, il colore cresce.", coat(.5f)),
    Render("Coprente", "I timbri si sommano e il tratto è subito pieno.") { mapOf(P.WET to 0f, P.GLAZE to 0f, P.FLOW to 1f) },
    Render("Impasto morbido", "Il colore si mescola con quello già sulla tela e si esaurisce piano.") { paste(.5f, .6f, .7f, .6f) },
    Render("Impasto deciso", "Molto colore, che trascina con sé quello sotto.") { paste(.15f, .85f, 1f, 1f) },
)
/** Una curva letta da un file, se è una curva: almeno due punti, in ordine e dentro il riquadro. */
fun curveOf(l: List<Pair<Float, Float>>): List<Pair<Float, Float>>? = l.filter { it.first.isFinite() && it.second.isFinite() }.map { it.first.coerceIn(0f, 1f) to it.second.coerceIn(0f, 1f) }.sortedBy { it.first }.distinctBy { it.first }.take(32).takeIf { it.size >= 2 }

private val TOUCH = listOf(P.TAPER_IN to P.TOUCH_IN, P.TAPER_OUT to P.TOUCH_OUT, P.TAPER_SIZE to P.TOUCH_SIZE, P.TAPER_OPACITY to P.TOUCH_OPACITY, P.TAPER_TIP to P.TOUCH_TIP, P.TAPER_PRESS to P.TOUCH_PRESS)
private val SECOND = listOf(P.SEC_J, P.SEC_S, P.PRESS_SEC, P.TILT_SEC)
private val TINTS = P.entries.filter { it.group == Group.COLOR }

const val MINE = "Personali"
val outlines get() = listOf(tr("Come nelle preferenze"), tr("Nessuno"), tr("Bianco"), tr("Nel colore scelto"))
val grainStarts get() = listOf(tr("Diversa a ogni timbro"), tr("Diversa a ogni tratto"), tr("Sempre uguale"))
/** Morbido: media i dettagli troppo fini. Nitido: li tiene quasi tutti. Netto: un punto dell'immagine o l'altro, senza sfumature. */
val tipFilters get() = listOf(tr("Morbido"), tr("Nitido"), tr("Netto"))
/** Da qui in su la combinazione è una fusione dei livelli: il suo numero più questo. */
const val DUAL_BLEND = 10
/** Il numero della combinazione che fa quella fusione: tre delle nostre sono la stessa cosa con un altro nome. */
fun dualOf(b: com.enricomika.prodraw.engine.Blend) = when (b) { com.enricomika.prodraw.engine.Blend.MULTIPLY -> 1f; com.enricomika.prodraw.engine.Blend.COLOR_BURN -> 3f; com.enricomika.prodraw.engine.Blend.LINEAR_BURN -> 4f; else -> DUAL_BLEND + b.id.toFloat() }
val dualModes get() = listOf(tr("Interseca"), tr("Sottrai"), tr("Contrasto"), tr("Incidi"), tr("Somma"))

object Defaults {
    private fun b(id: String, name: String, set: String, shape: String = "", grain: String = "", size: Float = .3f, opacity: Float = 1f, vararg v: Pair<P, Float>) =
        Brush(id, name, set, shape, grain, mapOf(*v), size = size, opacity = opacity)

    val sets = listOf("Schizzo", "Inchiostro", "Calligrafia", "Pittura", "Acquerello", "Aerografo", "Carboncini", "Pennarelli", "Texture", "Effetti")

    val brushes: List<Brush> = listOf(
        // Schizzo
        b("matita-hb", "Matita HB", "Schizzo", "", "carta", .3f, .9f, P.SPACING to .12f, P.HARDNESS to .55f, P.GRAIN_DEPTH to .85f, P.GRAIN_CONTRAST to 1.9f, P.GRAIN_BRIGHT to .12f, P.GRAIN_SCALE to .55f, P.FLOW to .55f, P.PRESS_SIZE to .35f, P.PRESS_OPACITY to .85f, P.PRESS_CURVE to 1.2f, P.TILT_SIZE to 4f, P.TILT_OPACITY to .6f, P.MIN_SIZE to 1.5f, P.MAX_SIZE to 36f),
        b("matita-bicolore", "Matita bicolore", "Schizzo", "", "carta", .35f, .95f, P.SPACING to .12f, P.HARDNESS to .5f, P.GRAIN_DEPTH to .8f, P.GRAIN_CONTRAST to 1.9f, P.GRAIN_BRIGHT to .15f, P.GRAIN_SCALE to .6f, P.FLOW to .6f, P.PRESS_SIZE to .3f, P.PRESS_OPACITY to .7f, P.TILT_SIZE to 4f, P.TILT_SEC to 1f, P.MIN_SIZE to 2f, P.MAX_SIZE to 40f),
        b("matita-6b", "Matita morbida 6B", "Schizzo", "punta-ruvida", "carta", .4f, .95f, P.SPACING to .1f, P.SCATTER to 1f, P.GRAIN_DEPTH to .9f, P.GRAIN_CONTRAST to 2.2f, P.GRAIN_BRIGHT to .1f, P.GRAIN_SCALE to .7f, P.FLOW to .5f, P.PRESS_SIZE to .4f, P.PRESS_OPACITY to .8f, P.TILT_SIZE to 4f, P.TILT_OPACITY to .5f, P.MIN_SIZE to 2f, P.MAX_SIZE to 70f),
        b("portamine", "Portamine", "Schizzo", "", "carta", .25f, .9f, P.SPACING to .15f, P.HARDNESS to .8f, P.GRAIN_DEPTH to .5f, P.GRAIN_SCALE to .4f, P.GRAIN_CONTRAST to 1.5f, P.GRAIN_BRIGHT to .2f, P.FLOW to .7f, P.PRESS_OPACITY to .7f, P.PRESS_SIZE to .1f, P.STREAMLINE to .15f, P.MIN_SIZE to 1.5f, P.MAX_SIZE to 14f),
        b("matita-blu", "Matita da bozza", "Schizzo", "punta-ruvida", "carta", .35f, .6f, P.SPACING to .1f, P.SCATTER to 1f, P.GRAIN_DEPTH to .8f, P.GRAIN_CONTRAST to 1.6f, P.GRAIN_BRIGHT to .15f, P.FLOW to .4f, P.PRESS_SIZE to .5f, P.PRESS_OPACITY to .6f, P.MAX_SIZE to 60f),
        b("pastello", "Pastello a cera", "Schizzo", "punta-ruvida", "tela", .45f, 1f, P.SPACING to .08f, P.SCATTER to 1f, P.GRAIN_DEPTH to 1f, P.GRAIN_CONTRAST to 3f, P.GRAIN_BRIGHT to .15f, P.GRAIN_SCALE to .8f, P.FLOW to .7f, P.PRESS_SIZE to .25f, P.PRESS_OPACITY to .5f, P.VAL_J to .04f, P.MIN_SIZE to 4f, P.MAX_SIZE to 110f),
        // Inchiostro
        b("penna-tecnica", "Penna tecnica", "Inchiostro", size = .3f, v = arrayOf(P.SPACING to .05f, P.STREAMLINE to .45f, P.MIN_SIZE to 1f, P.MAX_SIZE to 60f)),
        b("china", "China", "Inchiostro", size = .35f, v = arrayOf(P.SPACING to .04f, P.STREAMLINE to .5f, P.PRESS_SIZE to 1f, P.PRESS_CURVE to 1.1f, P.TAPER_IN to .25f, P.TAPER_OUT to .3f, P.MAX_SIZE to 90f)),
        b("pennino", "Pennino", "Inchiostro", size = .3f, v = arrayOf(P.SPACING to .04f, P.STREAMLINE to .35f, P.PRESS_SIZE to .92f, P.PRESS_CURVE to 1.7f, P.TAPER_IN to .1f, P.TAPER_OUT to .15f, P.MAX_SIZE to 60f)),
        b("gel", "Penna gel", "Inchiostro", size = .3f, v = arrayOf(P.SPACING to .06f, P.STREAMLINE to .3f, P.PRESS_SIZE to .25f, P.SPEED_SIZE to -.25f, P.MAX_SIZE to 40f)),
        b("pixel", "Pixel", "Inchiostro", size = .2f, v = arrayOf(P.SPACING to .05f, P.STREAMLINE to 0f, P.CUT to .5f, P.MIN_SIZE to 1f, P.MAX_SIZE to 32f)),
        b("inchiostro-secco", "Inchiostro secco", "Inchiostro", "setole", "carta", .4f, 1f, P.SPACING to .03f, P.STREAMLINE to .35f, P.FOLLOW to 1f, P.PRESS_SIZE to .85f, P.GRAIN_DEPTH to .6f, P.GRAIN_CONTRAST to 3f, P.GRAIN_BRIGHT to .3f, P.TAPER_OUT to .2f, P.MAX_SIZE to 140f),
        // Calligrafia
        b("punta-tronca", "Punta tronca", "Calligrafia", size = .35f, v = arrayOf(P.SPACING to .02f, P.STREAMLINE to .5f, P.ROUNDNESS to .18f, P.ANGLE to -45f, P.MAX_SIZE to 120f)),
        b("pennello-scrittura", "Pennello da scrittura", "Calligrafia", size = .4f, v = arrayOf(P.SPACING to .03f, P.STREAMLINE to .65f, P.PRESS_SIZE to .95f, P.TAPER_IN to .3f, P.TAPER_OUT to .4f, P.ROUNDNESS to .7f, P.ANGLE to -35f, P.MAX_SIZE to 140f)),
        b("monolinea", "Monolinea", "Calligrafia", size = .3f, v = arrayOf(P.SPACING to .04f, P.STREAMLINE to .8f, P.STABILIZE to .3f, P.MAX_SIZE to 80f)),
        b("penna-orientata", "Penna orientabile", "Calligrafia", size = .35f, v = arrayOf(P.SPACING to .02f, P.STREAMLINE to .4f, P.ROUNDNESS to .2f, P.AZIMUTH to 1f, P.PRESS_SIZE to .2f, P.MAX_SIZE to 120f)),
        // Pittura
        b("tondo", "Tondo", "Pittura", "setole", "", .4f, 1f, P.SPACING to .04f, P.FOLLOW to 1f, P.PRESS_SIZE to .7f, P.PRESS_OPACITY to .3f, P.FLOW to .8f, P.MAX_SIZE to 220f),
        b("due-tinte", "Due tinte", "Pittura", "setole", "", .45f, 1f, P.SPACING to .04f, P.FOLLOW to 1f, P.PRESS_SIZE to .5f, P.FLOW to .85f, P.PRESS_SEC to 1f, P.PRESS_CURVE to 1.3f, P.MAX_SIZE to 220f),
        b("olio", "Olio", "Pittura", "setole", "tela", .4f, 1f, P.SPACING to .08f, P.FOLLOW to 1f, P.PRESS_SIZE to .35f, P.WET to 1f, P.DILUTION to .35f, P.PULL to .75f, P.CHARGE to .85f, P.GRAIN_DEPTH to .25f, P.VAL_J to .03f, P.MAX_SIZE to 220f),
        b("piatto", "Piatto", "Pittura", "piatto", "", .4f, 1f, P.SPACING to .04f, P.FOLLOW to 1f, P.PRESS_OPACITY to .4f, P.FLOW to .85f, P.VAL_S to .02f, P.MAX_SIZE to 260f),
        b("guazzo", "Guazzo", "Pittura", "macchia", "carta", .4f, .95f, P.SPACING to .06f, P.SCATTER to .3f, P.PRESS_SIZE to .4f, P.GRAIN_DEPTH to .35f, P.GRAIN_CONTRAST to 1.8f, P.GRAIN_BRIGHT to .25f, P.FLOW to .9f, P.WET to 1f, P.DILUTION to .15f, P.PULL to .4f, P.MAX_SIZE to 240f),
        b("spatola", "Spatola", "Pittura", "piatto", "tela", .45f, 1f, P.SPACING to .06f, P.FOLLOW to 1f, P.ROUNDNESS to .35f, P.WET to 1f, P.DILUTION to .55f, P.PULL to .9f, P.CHARGE to .5f, P.GRAIN_DEPTH to .3f, P.GRAIN_CONTRAST to 2f, P.GRAIN_BRIGHT to .2f, P.MAX_SIZE to 300f),
        b("olio-grezzo", "Olio grezzo", "Pittura", "setole", "tela", .45f, 1f, P.SPACING to .07f, P.FOLLOW to 1f, P.PRESS_SIZE to .3f, P.WET to 1f, P.DILUTION to .25f, P.PULL to .8f, P.CHARGE to .7f, P.GRADE to .6f, P.GRAIN_DEPTH to .4f, P.GRAIN_CONTRAST to 1.8f, P.GRAIN_BRIGHT to .3f, P.GRAIN_J to .5f, P.PRESS_BLEED to .6f, P.VAL_J to .03f, P.MAX_SIZE to 240f),
        // Acquerello
        b("acquerello", "Lavatura", "Acquerello", "macchia", "carta", .5f, .55f, P.SPACING to .06f, P.SCATTER to 1f, P.FLOW to .35f, P.WET_EDGE to .85f, P.GRAIN_DEPTH to .3f, P.GRAIN_SCALE to 1.4f, P.PRESS_SIZE to .5f, P.PRESS_OPACITY to .4f, P.VAL_J to .03f, P.MAX_SIZE to 320f),
        b("acquerello-tondo", "Acquerello tondo", "Acquerello", "", "nuvole", .4f, .6f, P.SPACING to .05f, P.HARDNESS to .7f, P.FLOW to .4f, P.WET_EDGE to 1f, P.GRAIN_DEPTH to .45f, P.GRAIN_SCALE to 1.5f, P.PRESS_SIZE to .8f, P.TAPER_OUT to .1f, P.MAX_SIZE to 200f),
        b("sbavatura", "Sbavatura d'acqua", "Acquerello", "macchia", "nuvole", .55f, .4f, P.SPACING to .25f, P.JITTER to .4f, P.SCATTER to 1f, P.SIZE_J to .5f, P.FLOW to .3f, P.WET_EDGE to .7f, P.GRAIN_DEPTH to .6f, P.MAX_SIZE to 420f),
        b("bordi-bruciati", "Lavis bruciato", "Acquerello", "macchia", "carta", .45f, .8f, P.SPACING to .06f, P.SCATTER to 1f, P.FLOW to .5f, P.WET_EDGE to .3f, P.BURN to .8f, P.GRAIN_DEPTH to .25f, P.GRAIN_SCALE to 1.3f, P.PRESS_SIZE to .5f, P.PRESS_OPACITY to .3f, P.MAX_SIZE to 300f),
        b("bagnato", "Bagnato su bagnato", "Acquerello", "macchia", "nuvole", .5f, .9f, P.SPACING to .09f, P.SPACING_J to .3f, P.SCATTER to 1f, P.SIZE_J to .2f, P.PRESS_SIZE to .5f, P.PRESS_FLOW to .4f, P.WET to 1f, P.DILUTION to .25f, P.PULL to .45f, P.ATTACK to .95f, P.BLUR to .6f, P.BLUR_J to .4f, P.WET_J to .4f, P.GRAIN_DEPTH to .3f, P.GRAIN_SCALE to 1.5f, P.MAX_SIZE to 320f),
        // Aerografo
        b("aero-morbido", "Morbido", "Aerografo", size = .5f, opacity = .6f, v = arrayOf(P.SPACING to .06f, P.HARDNESS to 0f, P.FLOW to .18f, P.PRESS_OPACITY to .8f, P.STREAMLINE to 0f, P.MAX_SIZE to 800f)),
        b("aero-medio", "Medio", "Aerografo", size = .45f, opacity = .8f, v = arrayOf(P.SPACING to .05f, P.HARDNESS to .5f, P.FLOW to .3f, P.PRESS_OPACITY to .6f, P.STREAMLINE to 0f, P.MAX_SIZE to 600f)),
        b("aero-duro", "Duro", "Aerografo", size = .4f, v = arrayOf(P.SPACING to .04f, P.HARDNESS to 1f, P.PRESS_OPACITY to .5f, P.STREAMLINE to .1f, P.MAX_SIZE to 600f)),
        b("spray", "Bomboletta", "Aerografo", "spruzzo", "", .45f, 1f, P.SPACING to .12f, P.SCATTER to 1f, P.FLIP to 1f, P.FLOW to .6f, P.PRESS_OPACITY to .5f, P.SIZE_J to .15f, P.MAX_SIZE to 600f),
        // Carboncini
        b("carboncino", "Carboncino", "Carboncini", "punta-ruvida", "tela", .45f, 1f, P.SPACING to .07f, P.SCATTER to 1f, P.GRAIN_DEPTH to 1f, P.GRAIN_CONTRAST to 2.6f, P.GRAIN_BRIGHT to -.02f, P.FLOW to .45f, P.PRESS_OPACITY to .7f, P.PRESS_SIZE to .2f, P.TILT_SIZE to 3f, P.MAX_SIZE to 180f),
        b("fusaggine", "Fusaggine", "Carboncini", "piatto", "carta", .5f, .85f, P.SPACING to .05f, P.AZIMUTH to 1f, P.GRAIN_DEPTH to 1f, P.GRAIN_CONTRAST to 2.4f, P.FLOW to .35f, P.PRESS_OPACITY to .8f, P.MAX_SIZE to 260f),
        b("carbone-strisciato", "Carbone strisciato", "Carboncini", "punta-ruvida", "tela", .45f, .95f, P.SPACING to .05f, P.GRAIN_MOVING to 1f, P.GRAIN_START to 1f, P.GRAIN_FOLLOW to .65f, P.GRAIN_ZOOM to .5f, P.GRAIN_DEPTH to 1f, P.GRAIN_CONTRAST to 2.8f, P.FLOW to .4f, P.PRESS_OPACITY to .6f, P.PRESS_SIZE to .2f, P.PRESS_EASE to .3f, P.TILT_SIZE to 3f, P.MAX_SIZE to 200f),
        b("gessetto", "Gessetto", "Carboncini", "macchia", "tela", .4f, 1f, P.SPACING to .06f, P.SCATTER to 1f, P.GRAIN_DEPTH to 1f, P.GRAIN_CONTRAST to 3.4f, P.GRAIN_BRIGHT to .05f, P.GRAIN_SCALE to 1.2f, P.FLOW to .7f, P.PRESS_OPACITY to .5f, P.MAX_SIZE to 160f),
        // Pennarelli
        b("evidenziatore", "Evidenziatore", "Pennarelli", size = .4f, opacity = .4f, v = arrayOf(P.SPACING to .03f, P.ROUNDNESS to .3f, P.ANGLE to -60f, P.GLAZE to 1f, P.STREAMLINE to .3f, P.MAX_SIZE to 140f)),
        b("pennarello", "Pennarello", "Pennarelli", "", "carta", .4f, .8f, P.SPACING to .04f, P.HARDNESS to .92f, P.GLAZE to 1f, P.GRAIN_DEPTH to .12f, P.PRESS_SIZE to .15f, P.STREAMLINE to .3f, P.MAX_SIZE to 120f),
        b("pennarello-pennello", "Pennarello a pennello", "Pennarelli", size = .4f, opacity = .85f, v = arrayOf(P.SPACING to .03f, P.HARDNESS to .95f, P.GLAZE to 1f, P.PRESS_SIZE to .85f, P.TAPER_OUT to .15f, P.STREAMLINE to .35f, P.MAX_SIZE to 130f)),
        // Texture
        b("spugna", "Spugna", "Texture", "spugna", "", .5f, 1f, P.SPACING to .35f, P.SCATTER to 1f, P.FLIP to 1f, P.FLOW to .7f, P.PRESS_OPACITY to .6f, P.SIZE_J to .2f, P.MAX_SIZE to 500f),
        b("schizzi", "Schizzi", "Texture", "spruzzo", "", .5f, 1f, P.SPACING to .6f, P.JITTER to .8f, P.SCATTER to 1f, P.FLIP to 1f, P.SIZE_J to .7f, P.MAX_SIZE to 600f),
        b("tratteggio", "Trama intrecciata", "Texture", "", "trama", .5f, .8f, P.SPACING to .05f, P.HARDNESS to .4f, P.GRAIN_DEPTH to 1f, P.GRAIN_CONTRAST to 2f, P.FLOW to .5f, P.PRESS_OPACITY to .6f, P.MAX_SIZE to 400f),
        b("foglie", "Foglie", "Texture", "foglia", "", .4f, 1f, P.SPACING to .45f, P.JITTER to 1.2f, P.SCATTER to 1f, P.SIZE_J to .5f, P.VAL_J to .12f, P.HUE_J to .04f, P.MAX_SIZE to 200f),
        b("carbone-tela", "Carboncino su tela", "Texture", "macchia", "", .45f, 1f, P.SPACING to .06f, P.SCATTER to 1f, P.FLOW to .7f, P.PRESS_OPACITY to .5f, P.PRESS_SIZE to .3f, P.MAX_SIZE to 220f, P.DUAL_MODE to 1f, P.DUAL_SIZE to 1.3f)
            .copy(dual = b("d1", "Trama", "", "punta-ruvida", "tela", .5f, 1f, P.SPACING to .22f, P.SCATTER to 1f, P.JITTER to .5f, P.SIZE_J to .4f, P.GRAIN_DEPTH to 1f, P.GRAIN_CONTRAST to 2.6f)),
        b("muro", "Muro scrostato", "Texture", "piatto", "", .5f, 1f, P.SPACING to .04f, P.FOLLOW to 1f, P.FLOW to .9f, P.PRESS_OPACITY to .3f, P.MAX_SIZE to 340f, P.DUAL_MODE to 2f, P.DUAL_SIZE to .9f)
            .copy(dual = b("d2", "Scaglie", "", "spugna", "nuvole", .5f, 1f, P.SPACING to .6f, P.SCATTER to 1f, P.JITTER to 1f, P.SIZE_J to .7f, P.FLIP to 1f, P.FLOW to .8f)),
        // Effetti
        b("coriandoli", "Coriandoli", "Effetti", size = .3f, v = arrayOf(P.SPACING to .7f, P.JITTER to 2.4f, P.SCATTER to 1f, P.ROUNDNESS to .5f, P.SIZE_J to .5f, P.HUE_J to 1f, P.MAX_SIZE to 120f)),
        b("stelle", "Stelle", "Effetti", "stella", "", .35f, 1f, P.SPACING to .8f, P.JITTER to 2.5f, P.SCATTER to 1f, P.SIZE_J to .9f, P.FLOW_J to .5f, P.MAX_SIZE to 140f),
        b("foglia-oro", "Foglia d'oro", "Effetti", "macchia", "nuvole", .4f, 1f, P.SPACING to .06f, P.SCATTER to 1f, P.PRESS_SIZE to .3f, P.GRAIN_DEPTH to .55f, P.GRAIN_CONTRAST to 2.6f, P.GRAIN_BRIGHT to .3f, P.VAL_J to .08f, P.MATTER to 1f, P.METAL to 1f, P.ROUGH to .45f, P.ROUGH_GRAIN to .7f, P.MAX_SIZE to 260f).copy(sheen = "nuvole"),
        b("neon", "Luce al neon", "Effetti", size = .4f, opacity = .9f, v = arrayOf(P.SPACING to .05f, P.HARDNESS to .15f, P.FLOW to .35f, P.STREAMLINE to .6f, P.MAX_SIZE to 200f)),
    )

    /** I nomi che si mostrano tradotti: pennelli, raccolte e tavolozze di serie. */
    internal val words by lazy { (brushes.flatMap { listOfNotNull(it.name, it.dual?.name) } + sets + MINE + listOf("Recenti", "Cestino", "Nuovo pennello", "Base", "Pelle", "Bosco", "Mare", "Tramonto", "Notte", "Seppia", "Brace", "Muschio", "Grigi")).toHashSet() }
    val brush = brushes.first { it.id == "china" }
    val smudge = brushes.first { it.id == "aero-medio" }
    val eraser = brushes.first { it.id == "aero-duro" }
}

/** Un nome da mostrare: quelli di serie si salvano sempre in italiano, così un pennello resta lo stesso in ogni lingua, e si traducono qui. */
fun shown(name: String) = if (name in Defaults.words) tr(name) else name
/** Il contrario, per un nome scritto a mano: se è quello di una raccolta di serie torna alla sua. */
fun kept(name: String) = (Defaults.sets + MINE).firstOrNull { shown(it).equals(name.trim(), true) } ?: name
val Brush.title get() = shown(name)

/** Una punta o una grana trovata, con i pennelli che la usano. */
class TipHit(val key: String, val name: String, val brushes: List<String>)

private fun plain(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

/**
 * Cerca tra quelle pronte ([base]) e tra le immagini dei pennelli, sia per nome sia per pennello che le usa:
 * tutte le parole devono comparire. Prima chi ce l'ha nel nome. [of]: quali porta un pennello.
 */
fun tipHits(base: Map<String, String>, brushes: List<Brush>, query: String, of: (Brush) -> List<String>): List<TipHit> {
    val users = LinkedHashMap<String, MutableList<Brush>>(); for (k in base.keys) users[k] = ArrayList()
    for (b in brushes) for (x in listOfNotNull(b, b.dual)) for (k in of(x)) if (k in base && k.isNotEmpty() || k.startsWith("file:")) users.getOrPut(k) { ArrayList() }.let { if (b !in it) it.add(b) }
    val words = plain(query).split(' ').filter { it.isNotBlank() }
    return users.mapNotNull { (k, l) -> val name = base[k]?.let { tr(it) } ?: l.first().title; val own = plain(name); val all = own + "\n" + l.joinToString("\n") { plain(it.title + " " + shown(it.category)) }
        if (words.all { it in all }) TipHit(k, name, l.map { it.title }.distinct()) to words.all { it in own } else null }.sortedByDescending { it.second }.map { it.first } }
