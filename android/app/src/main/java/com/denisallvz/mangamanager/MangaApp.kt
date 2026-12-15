package com.denisallvz.mangamanager

import android.app.Application
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.denisallvz.mangamanager.data.Downloads
import com.denisallvz.mangamanager.data.Library
import com.denisallvz.mangamanager.work.Jobs

class MangaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (!Python.isStarted()) Python.start(AndroidPlatform(this))
        Library.init(this)
        Downloads.init(this)
        com.denisallvz.mangamanager.data.Community.init(this)
        Jobs.createChannels(this)
        Jobs.scheduleWeekly(this)
        Jobs.scheduleCommunity(this)
        Downloads.resumeIfPending(this)
    }
}
