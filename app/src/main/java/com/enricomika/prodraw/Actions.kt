package com.enricomika.prodraw

import android.view.KeyEvent
import com.enricomika.prodraw.engine.Tool
import com.enricomika.prodraw.engine.V

/** Azioni che si possono assegnare a un gesto o mettere nel menu rapido. */
enum class Act(val raw: String) {
    NONE("Niente"), QUICK("Menu rapido"), UNDO("Annulla"), REDO("Ripeti"), PICK("Contagocce"), SWAP_COLOR("Colore precedente"),
    ERASER("Pennello o gomma"), LAST_BRUSH("Pennello precedente"), BRUSHES("Pennelli"), COLORS("Colori"), LAYERS("Livelli"),
    NEW_LAYER("Nuovo livello"), DUPLICATE("Duplica il livello"), MERGE_DOWN("Unisci giù"), ALPHA_LOCK("Blocca alfa"), CLEAR("Svuota il livello"),
    CLIPBOARD("Pannello copia e incolla"), COPY("Copia"), CUT("Taglia"), PASTE("Incolla"), SELECT("Selezione"), DESELECT("Deseleziona"), TRANSFORM("Trasforma"),
    FIT("Adatta allo schermo"), MIRROR("Specchia la tela"), FULLSCREEN("Nascondi l'interfaccia"), REFERENCE("Finestra di riferimento"), SAVE("Salva"), RECOLOR("Ricolora toccando"), PHOTO("Scatta una foto"), NEXT_QUICK("Menu rapido successivo"), FIND_LAYER("Scegli un livello toccando"), RESELECT("Riprendi l'ultima selezione"), PICK_BRUSH("Contagocce dei pennelli"), VERSIONS("Versioni del disegno"), NEXT_DECK("Disposizione successiva"), COMPOSE("Componi le pillole");
    val label get() = tr(raw)

    companion object { val quickDefaults = listOf(NEW_LAYER, MIRROR, COPY, PASTE, CLEAR, MERGE_DOWN) }
}

/** Un dito sulla tela: disegna come sempre, oppure la sposta o la ingrandisce. */
enum class Nav { DRAW, MOVE, ZOOM }

/** I suoni di conferma: un'azione riuscita, una che non si può fare, un gesto riconosciuto. */
enum class Cue { OK, NO, TICK;
    companion object { private val bad = Regex("\\b[Nn]on\\b|[Bb]loccat|massimo|[Nn]ascosto|[Ss]ervono|[Tt]roppi|Ci stanno|Gli effetti si|Prima |vuota\\b|[Nn]essun" +
            "|\\b[Nn]ot\\b|\\b[Nn]o\\b|n't\\b|\\b[Ll]ocked|[Uu]nreadable|[Ff]ailed|[Nn]othing|maximum|hidden|are needed|[Tt]oo many|There's room|^Paint effects|^First |empty\\b")
        private val good = Regex("^Privato|^Alfa|nel cestino|^Si vede|^Colore|^Private|^Alpha|in the bin|^Only|^Color")
        /** I nomi dati da chi disegna, tra virgolette: “Prima del colore” non è un rifiuto. */
        private val names = Regex("“[^”]*”")
        /** Dal testo di un avviso a come suona. */
        fun of(said: String): Cue { val m = said.replace(names, ""); return if (bad.containsMatchIn(m) && !good.containsMatchIn(m)) NO else OK } } }

/** Un menu rapido: sei azioni attorno al punto toccato. */
data class Quick(val name: String, val acts: List<Act> = Act.quickDefaults)

/** Gesti a cui si può cambiare azione. */
enum class Gesture(val raw: String, val def: Act) {
    TAP1("Tocco con un dito (quando disegna la penna)", Act.NONE),
    HOLD1("Tieni premuto fermo", Act.PICK),
    TAP2("Tocco con due dita", Act.UNDO), TAP3("Tocco con tre dita", Act.REDO), TAP4("Tocco con quattro dita", Act.FULLSCREEN),
    PINCH("Pizzico veloce", Act.FIT),
    DOWN3("Tre dita verso il basso", Act.CLIPBOARD), UP3("Tre dita verso l'alto", Act.QUICK), SCRUB3("Tre dita avanti e indietro", Act.CLEAR),
    VOL_UP("Tasto volume su", Act.NONE), VOL_DOWN("Tasto volume giù", Act.NONE),;
    val label get() = tr(raw) }

/** Una scorciatoia da tastiera. Lo stesso elenco serve ai tasti, all'aiuto e alla finestra di sistema (Meta + /). */
class Key(private val set: String, private val raw: String, val code: Int, val ctrl: Boolean = false, val shift: Boolean = false, val run: (Editor) -> Unit) {
    val group get() = tr(set); val label get() = tr(raw)
    val text get() = (if (ctrl) tr("Ctrl + ") else "") + (if (shift) tr("Maiusc + ") else "") + (names[code]?.let { tr(it) } ?: KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_"))

    companion object {
        private val names = mapOf(KeyEvent.KEYCODE_LEFT_BRACKET to "[", KeyEvent.KEYCODE_RIGHT_BRACKET to "]", KeyEvent.KEYCODE_ENTER to "Invio", KeyEvent.KEYCODE_ESCAPE to "Esc", KeyEvent.KEYCODE_FORWARD_DEL to "Canc", KeyEvent.KEYCODE_DEL to "Backspace",
            KeyEvent.KEYCODE_EQUALS to "+", KeyEvent.KEYCODE_PLUS to "+", KeyEvent.KEYCODE_MINUS to "−", KeyEvent.KEYCODE_TAB to "Tab", KeyEvent.KEYCODE_0 to "0")

        val all: List<Key> = listOf(
            Key(tr("Modifica"), tr("Annulla"), KeyEvent.KEYCODE_Z, ctrl = true) { it.undo() },
            Key(tr("Modifica"), tr("Ripeti"), KeyEvent.KEYCODE_Z, true, true) { it.redo() }, Key(tr("Modifica"), tr("Ripeti"), KeyEvent.KEYCODE_Y, true) { it.redo() },
            Key(tr("Modifica"), tr("Copia"), KeyEvent.KEYCODE_C, true) { it.run(Act.COPY) }, Key(tr("Modifica"), tr("Taglia"), KeyEvent.KEYCODE_X, true) { it.run(Act.CUT) }, Key(tr("Modifica"), tr("Incolla"), KeyEvent.KEYCODE_V, true) { it.run(Act.PASTE) },
            Key(tr("Modifica"), tr("Svuota il livello o la selezione"), KeyEvent.KEYCODE_FORWARD_DEL) { it.run(Act.CLEAR) }, Key(tr("Modifica"), tr("Svuota il livello o la selezione"), KeyEvent.KEYCODE_DEL) { it.run(Act.CLEAR) },
            Key(tr("Modifica"), tr("Conferma"), KeyEvent.KEYCODE_ENTER) { it.confirm() }, Key(tr("Modifica"), tr("Annulla l'operazione in corso"), KeyEvent.KEYCODE_ESCAPE) { it.back(false) },
            Key(tr("Modifica"), tr("Salva"), KeyEvent.KEYCODE_S, true) { it.run(Act.SAVE) }, Key(tr("Modifica"), tr("Versioni del disegno"), KeyEvent.KEYCODE_S, true, true) { it.run(Act.VERSIONS) },
            Key(tr("Strumenti"), tr("Pennello"), KeyEvent.KEYCODE_B) { it.switchTool(Tool.BRUSH) }, Key(tr("Strumenti"), tr("Sfumino"), KeyEvent.KEYCODE_R) { it.switchTool(Tool.SMUDGE) }, Key(tr("Strumenti"), tr("Gomma"), KeyEvent.KEYCODE_E) { it.switchTool(Tool.ERASER) },
            Key(tr("Strumenti"), tr("Contagocce"), KeyEvent.KEYCODE_I) { it.run(Act.PICK) }, Key(tr("Strumenti"), tr("Colore precedente"), KeyEvent.KEYCODE_X) { it.run(Act.SWAP_COLOR) },
            Key(tr("Strumenti"), tr("Contagocce dei pennelli"), KeyEvent.KEYCODE_I, shift = true) { it.run(Act.PICK_BRUSH) },
            Key(tr("Strumenti"), tr("Pennello più piccolo"), KeyEvent.KEYCODE_LEFT_BRACKET) { it.step(-.02f, 0f) }, Key(tr("Strumenti"), tr("Pennello più grande"), KeyEvent.KEYCODE_RIGHT_BRACKET) { it.step(.02f, 0f) },
            Key(tr("Strumenti"), tr("Meno opacità"), KeyEvent.KEYCODE_LEFT_BRACKET, shift = true) { it.step(0f, -.05f) }, Key(tr("Strumenti"), tr("Più opacità"), KeyEvent.KEYCODE_RIGHT_BRACKET, shift = true) { it.step(0f, .05f) },
            Key(tr("Selezione"), tr("Selezione"), KeyEvent.KEYCODE_S) { it.run(Act.SELECT) }, Key(tr("Selezione"), tr("Trasforma"), KeyEvent.KEYCODE_V) { it.run(Act.TRANSFORM) },
            Key(tr("Selezione"), tr("Seleziona tutto"), KeyEvent.KEYCODE_A, true) { it.engine.selectAll() }, Key(tr("Selezione"), tr("Deseleziona"), KeyEvent.KEYCODE_D, true) { it.run(Act.DESELECT) }, Key(tr("Selezione"), tr("Inverti la selezione"), KeyEvent.KEYCODE_I, true, true) { it.engine.selectInvert() },
            Key(tr("Livelli"), tr("Nuovo livello"), KeyEvent.KEYCODE_N, true, true) { it.run(Act.NEW_LAYER) }, Key(tr("Livelli"), tr("Duplica il livello"), KeyEvent.KEYCODE_J, true) { it.run(Act.DUPLICATE) }, Key(tr("Livelli"), tr("Unisci giù"), KeyEvent.KEYCODE_E, true) { it.run(Act.MERGE_DOWN) },
            Key(tr("Vista"), tr("Ingrandisci"), KeyEvent.KEYCODE_EQUALS) { it.zoom(1.25f) }, Key(tr("Vista"), tr("Riduci"), KeyEvent.KEYCODE_MINUS) { it.zoom(.8f) }, Key(tr("Vista"), tr("Adatta allo schermo"), KeyEvent.KEYCODE_0) { it.fitView() },
            Key(tr("Vista"), tr("Nascondi l'interfaccia"), KeyEvent.KEYCODE_TAB) { it.run(Act.FULLSCREEN) }, Key(tr("Vista"), tr("Disposizione successiva"), KeyEvent.KEYCODE_D) { it.run(Act.NEXT_DECK) }, Key(tr("Vista"), tr("Finestra di riferimento"), KeyEvent.KEYCODE_F) { it.run(Act.REFERENCE) },
            Key(tr("Pannelli"), tr("Livelli"), KeyEvent.KEYCODE_L) { it.run(Act.LAYERS) }, Key(tr("Pannelli"), tr("Colori"), KeyEvent.KEYCODE_C) { it.run(Act.COLORS) }, Key(tr("Pannelli"), tr("Pennelli"), KeyEvent.KEYCODE_P) { it.run(Act.BRUSHES) }, Key(tr("Pannelli"), tr("Menu rapido"), KeyEvent.KEYCODE_Q) { it.run(Act.QUICK) },
        )

        /** Vero se il tasto è una scorciatoia (eseguita). */
        fun press(ed: Editor, e: KeyEvent): Boolean {
            val code = when (e.keyCode) { KeyEvent.KEYCODE_NUMPAD_ENTER -> KeyEvent.KEYCODE_ENTER; KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_NUMPAD_ADD -> KeyEvent.KEYCODE_EQUALS; KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> KeyEvent.KEYCODE_MINUS; KeyEvent.KEYCODE_NUMPAD_0 -> KeyEvent.KEYCODE_0; else -> e.keyCode }
            if (e.isAltPressed || e.isMetaPressed) return false
            // Con una trasformazione aperta le frecce spostano di un pixel, di dieci con Maiusc.
            val arrow = when (code) { KeyEvent.KEYCODE_DPAD_LEFT -> V(-1f, 0f); KeyEvent.KEYCODE_DPAD_RIGHT -> V(1f, 0f); KeyEvent.KEYCODE_DPAD_UP -> V(0f, -1f); KeyEvent.KEYCODE_DPAD_DOWN -> V(0f, 1f); else -> null }
            if (arrow != null) { if (ed.mode != Mode.TRANSFORM) return false; ed.edit("frecce") { it.move(arrow * if (e.isShiftPressed) 10f else 1f) }; return true }
            val k = all.firstOrNull { it.code == code && it.ctrl == e.isCtrlPressed && it.shift == (e.isShiftPressed && code != KeyEvent.KEYCODE_EQUALS) } ?: return false
            if (e.repeatCount > 0 && code !in listOf(KeyEvent.KEYCODE_Z, KeyEvent.KEYCODE_Y, KeyEvent.KEYCODE_LEFT_BRACKET, KeyEvent.KEYCODE_RIGHT_BRACKET, KeyEvent.KEYCODE_EQUALS, KeyEvent.KEYCODE_MINUS)) return true
            k.run(ed); return true
        }
    }
}
