package com.nishant.jarvis

import android.app.Application

class JarvisApp : Application(), androidx.work.Configuration.Provider {
    override val workManagerConfiguration: androidx.work.Configuration get() = androidx.work.Configuration.Builder().setMinimumLoggingLevel(android.util.Log.INFO).build()
    companion object { @Volatile var ctx: android.content.Context? = null }
    override fun onCreate() {
        super.onCreate()
        ctx = applicationContext
        // v1.57.2 mic gate: is a JARVIS screen on (Android's "in use" for the microphone)?
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: android.app.Activity) { MicGate.onActivityStarted() }
            override fun onActivityStopped(a: android.app.Activity) { MicGate.onActivityStopped() }
            override fun onActivityCreated(a: android.app.Activity, b: android.os.Bundle?) {}
            override fun onActivityResumed(a: android.app.Activity) {}
            override fun onActivityPaused(a: android.app.Activity) {}
            override fun onActivitySaveInstanceState(a: android.app.Activity, b: android.os.Bundle) {}
            override fun onActivityDestroyed(a: android.app.Activity) {}
        })
        Prefs.init(this)
        try { IshaBoss.migrateIfDevice(this) } catch (_: Throwable) {}   // v1.67: ISHA becomes the one he talks to (once)
        AppCtx.ctx = applicationContext; try { LangRuntime.init(this) } catch (_: Throwable) {}   // v1.39 Bhasha + Connect apps
        ActionLog.store = ActionLogPrefs   // v1.36 "Last action" log
        try { RiskUi.init(this) } catch (_: Throwable) {}
        try { ModesAndroid.restoreOnLaunch(this) } catch (_: Throwable) {}   // v1.56: the mode that was on keeps its notification after a restart   // v1.53 "kam poochho": permission mode + Hamesha allow + Undo/Ruko chip
        try { Prefs.migrateV113() } catch (_: Exception) {}
        try { Prefs.migrateV1141() } catch (_: Exception) {}
        try { Prefs.migrateV134() } catch (_: Exception) {}
        try { Prefs.migrateV1451() } catch (_: Exception) {}   // v1.45.1: HUD back as the look for anyone who never picked one
        Assistant.init(this)
        try { ChatStore.init(this) } catch (_: Exception) {}   // v1.24 on-device JARVIS chat history
        PowerPack.init(this)
        BrainEngine.init(this)   // v1.16
        try { com.nishant.jarvis.os.KarenOs.startBackground(this) } catch (t: Throwable) { Err.log("KarenOs", t) }   // v1.69 Karen OS (db, approvals → tasks, WorkManager)
        try { McuStore.init(this); McuEco.schedule(this) } catch (_: Exception) {}   // v1.21 MCU ecosystem
        try { if (EditRunner.interruptedFirstTime(this)) EditExportService.notifyInterrupted(this) } catch (_: Throwable) {}   // v1.55 never silently forget an edit
    }
}
