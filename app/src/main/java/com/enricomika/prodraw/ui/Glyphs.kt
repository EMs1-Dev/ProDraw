package com.enricomika.prodraw.ui

import androidx.compose.ui.graphics.vector.ImageVector
import com.enricomika.prodraw.brush.MINE

/** Le icone tra cui scegliere quella di una raccolta di pennelli. I nomi finiscono nei file: non vanno cambiati. */
object Glyphs {
    private val star = Icons.i("M12,3.500l2.600,5.400l5.900,0.800l-4.300,4.100l1,5.900L12,16.900l-5.200,2.800l1,-5.900L3.500,9.700l5.900,-0.800z")
    val all: Map<String, ImageVector> = linkedMapOf(
        "cartella" to Icons.Folder, "matita" to Icons.Pencil, "pennino" to Icons.i("M12,3l5,8l-3,6h-4l-3,-6z", "M12,3v8", "M9,20h6"), "piuma" to Icons.i("M20,4c-8,0 -13,5 -13,12c7,0 12,-4 13,-12z", "M4,20L14,10"),
        "pennello" to Icons.Brush, "goccia" to Icons.Drop, "spruzzo" to Icons.i("M6,10h7v10H6z", "M8,10V7h3v3", "M16,7.500v0.100", "M19,5v0.100", "M19,10v0.100", "M21.500,7.500v0.100"), "carbone" to Icons.i("M4,17L15,4l5,4L9,21z", "M12,7.500l5,4"),
        "pennarello" to Icons.i("M8,13h8v7.500H8z", "M9.500,13l1,-4V5.500l3,-2V9l1,4"), "trama" to Icons.Guide, "stella" to star, "persona" to Icons.i("M12,4.500a3.500,3.500 0 1 0 0.010,0z", "M5,20c0.500,-4 3,-6 7,-6s6.500,2 7,6"),
        "gomma" to Icons.Eraser, "sfumino" to Icons.Smudge, "timbro" to Icons.Stamp, "testo" to Icons.Text, "immagine" to Icons.Image, "cubo" to Icons.Cube, "occhio" to Icons.Eye, "luce" to Icons.Light,
        "cuore" to Icons.i("M12,20C5,15 3.500,12 3.500,9a4.300,4.300 0 0 1 8.500,-1.200a4.300,4.300 0 0 1 8.500,1.200C20.500,12 19,15 12,20z"), "foglia" to Icons.i("M5,19C4,10 10,4 20,4C20,14 14,20 5,19z", "M5,19L14,10"),
        "fiore" to Icons.i("M12,9.800a2.200,2.200 0 1 0 0.010,0z", "M12,9.800c-3,-2 -3,-6 0,-6.300c3,0.300 3,4.300 0,6.300z", "M12,14.200c-3,2 -3,6 0,6.300c3,-0.300 3,-4.300 0,-6.300z", "M9.800,12c-2,-3 -6,-3 -6.300,0c0.300,3 4.300,3 6.300,0z", "M14.200,12c2,-3 6,-3 6.300,0c-0.300,3 -4.300,3 -6.300,0z"),
        "sole" to Icons.i("M12,8.500a3.500,3.500 0 1 0 0.010,0z", "M12,3v2", "M12,19v2", "M3,12h2", "M19,12h2", "M5.600,5.600l1.400,1.400", "M17,17l1.400,1.400", "M5.600,18.400l1.400,-1.400", "M17,7l1.400,-1.400"), "luna" to Icons.i("M19,14.500A8,8 0 1 1 10,4.500a6.500,6.500 0 0 0 9,10z"),
        "nuvola" to Icons.i("M7,18a4,4 0 0 1 0,-8a5,5 0 0 1 9.600,-1.200A4.600,4.600 0 0 1 17,18z"), "fiamma" to Icons.i("M12,3c1,4 5.500,6 5.500,11a5.500,5.500 0 0 1 -11,0c0,-2.500 1.500,-3.500 2,-5.500c1.500,0.500 2,1.500 2.200,2.800C12,9 12.500,6 12,3z"),
        "fulmine" to Icons.i("M13,3L6,13.500h5L10.500,21L18,10h-5.500z"), "monte" to Icons.i("M3,19l6.500,-11l4,6.500l2,-3L21,19z"), "onda" to Icons.Curve)
    private val own = mapOf("Schizzo" to "matita", "Inchiostro" to "pennino", "Calligrafia" to "piuma", "Pittura" to "pennello", "Acquerello" to "goccia", "Aerografo" to "spruzzo", "Carboncini" to "carbone", "Pennarelli" to "pennarello", "Texture" to "trama", "Effetti" to "stella", MINE to "persona")
    /** L'icona [name], o quella di serie della raccolta [set]. */
    fun of(name: String, set: String) = all[name] ?: all.getValue(own[set] ?: "cartella")
}
