package com.lagradost.cloudstream3.ui.activation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rapport 4.9.7 (blocage sur un téléphone à 4 Go) : la trace envoyée était coupée à 12 000
 * caractères au milieu de la liste des extensions chargées, si bien que la pile du fil
 * principal (« où l'appli était bloquée ») n'arrivait jamais. [MissaCrashReporter.summarizeAnrTrace]
 * doit garder l'en-tête utile et la pile du fil principal, et laisser tomber la liste.
 */
class MissaCrashReporterTest {

    private fun sampleTrace(extensions: Int): String = buildString {
        append("----- pid 1234 at 2026-11-29 04:38:53 -----\n")
        append("Cmd line: com.missatv.app\n")
        append("Build fingerprint: 'Marque/Modele:11/RP1A/1:user/release-keys'\n")
        append("Dumping registered class loaders\n")
        repeat(extensions) { i ->
            append("#").append(i).append(" dalvik.system.PathClassLoader: [/data/user/0/com.missatv.app/files/Extensions/")
            append("httpsraw.githubusercontent.comexemple").append(i).append("repo.json/Extension").append(i).append(".cs3], parent #2\n")
        }
        append("Done dumping class loaders\n")
        append("Classes initialized: 9838 in 23.838s\n")
        append("Libraries: ").append("libexemple.so ".repeat(200)).append('\n')
        append("Heap: 3% free, 105MB/109MB; 1958081 objects\n")
        append("ProcessMarkStack:\tSum: 7.840s\n".repeat(40))
        append('\n')
        append("\"OkHttp ConnectionPool\" prio=5 tid=30 TimedWaiting\n")
        append("  at java.lang.Object.wait(Native method)\n\n")
        append("\"main\" prio=5 tid=1 Blocked\n")
        append("  at com.lagradost.cloudstream3.ui.universe.MediaUniverseViewModel.projectUniverse(MediaUniverseViewModel.kt:1500)\n")
        append("  - waiting to lock <0x0a> held by thread 23\n\n")
        append("\"DefaultDispatcher-worker-3\" prio=5 tid=23 Runnable\n")
        append("  at com.lagradost.cloudstream3.ui.universe.MissaChannelMerge.merge(MissaChannelMerge.kt:40)\n\n")
        repeat(60) { i -> append("\"Fil-inutile-").append(i).append("\" prio=5 tid=").append(100 + i).append(" Waiting\n  at java.lang.Object.wait(Native method)\n\n") }
    }

    @Test
    fun keepsMainThreadAndHeapWhenExtensionListIsHuge() {
        val full = sampleTrace(extensions = 300)
        assertTrue(full.length > 12_000)
        val out = MissaCrashReporter.summarizeAnrTrace(full, 11_000)
        assertTrue(out.length <= 11_000)
        assertTrue("pile du fil principal", "MediaUniverseViewModel.projectUniverse" in out)
        assertTrue("fil qui tient le verrou", "MissaChannelMerge.merge" in out)
        assertTrue("état de la mémoire", "Heap: 3% free" in out)
        assertTrue("nombre de chargeurs", "[300 chargeurs de classes, liste omise]" in out)
        assertFalse("liste des extensions omise", "Extension42.cs3" in out)
        assertFalse("fils sans intérêt omis", "Fil-inutile-5" in out)
    }

    @Test
    fun mainThreadComesFirst() {
        val out = MissaCrashReporter.summarizeAnrTrace(sampleTrace(extensions = 300), 11_000)
        assertTrue(out.indexOf("\"main\"") < out.indexOf("DefaultDispatcher-worker-3"))
    }

    @Test
    fun shortTraceIsKeptAsIs() {
        val short = "\"main\" prio=5 tid=1 Native\n  at android.os.MessageQueue.nativePollOnce(Native method)\n"
        assertTrue(MissaCrashReporter.summarizeAnrTrace(short, 11_000) == short)
    }
}
