package com.enricomika.prodraw

import android.app.Application
import android.content.res.Configuration
import com.enricomika.prodraw.engine.Engine
import com.enricomika.prodraw.io.ArtworkStore
import com.enricomika.prodraw.io.Profiles
import com.enricomika.prodraw.io.Settings

class App : Application() {
    val engine by lazy { Engine(this) }
    val store by lazy { ArtworkStore(this) }
    val cloud by lazy { com.enricomika.prodraw.io.Cloud(this) }
    val profiles by lazy { Profiles(this) }
    val settings by lazy { Settings(this) }

    override fun onCreate() { super.onCreate(); Lang.load(this) }
    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); val was = Lang.code; Lang.load(this); if (Lang.code != was) LastWidget.refresh(this) }
}
