package com.enricomika.prodraw

import android.app.Application
import com.enricomika.prodraw.engine.Engine
import com.enricomika.prodraw.io.ArtworkStore
import com.enricomika.prodraw.io.Profiles
import com.enricomika.prodraw.io.Settings

class App : Application() {
    val engine by lazy { Engine(this) }
    val store by lazy { ArtworkStore(this) }
    val profiles by lazy { Profiles(this) }
    val settings by lazy { Settings(this) }
}
