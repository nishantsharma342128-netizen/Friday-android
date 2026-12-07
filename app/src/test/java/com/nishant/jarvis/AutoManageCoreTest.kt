package com.nishant.jarvis

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class AutoManageCoreTest {
    @Test
    fun approvalGateBlocksUnapprovedMutations() {
        val root = createTempDirectory("am_test").toFile()
        try {
            val work = AutoManageCore.workingSourceDir(root).apply { mkdirs() }
            File(work, "Main.kt").writeText("val v = 1")
            val prop = AutoManageCore.UpdateProposal(
                id = "p1", title = "Test", summary = "s",
                bugsFound = emptyList(), improvements = emptyList(),
                newVersion = "0.8.1", changelog = "fix",
                fileEdits = listOf(AutoManageCore.FileEdit("Main.kt", "bump", "val v = 1", "val v = 2")),
                siteUpdate = null,
                status = AutoManageCore.ProposalStatus.PENDING_APPROVAL
            )
            var threw = false
            try {
                AutoManageCore.applyApprovedSourceProposal(root, prop)
            } catch (_: IllegalStateException) {
                threw = true
            }
            assertTrue("Unapproved proposal MUST be blocked", threw)
            assertEquals("val v = 1", File(work, "Main.kt").readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun approvedInPlaceEditCreatesBackupAndRollsBack() {
        val root = createTempDirectory("am_test2").toFile()
        try {
            val orig = AutoManageCore.originalSourceDir(root).apply { mkdirs() }
            val work = AutoManageCore.workingSourceDir(root).apply { mkdirs() }
            File(orig, "Main.kt").writeText("val v = 1")
            File(work, "Main.kt").writeText("val v = 1")

            val prop = AutoManageCore.ApprovalGate.approve(
                AutoManageCore.UpdateProposal(
                    id = "p2", title = "Bump", summary = "s",
                    bugsFound = emptyList(), improvements = emptyList(),
                    newVersion = "0.8.1", changelog = "bump",
                    fileEdits = listOf(AutoManageCore.FileEdit("Main.kt", "bump", "val v = 1", "val v = 2")),
                    siteUpdate = null
                )
            )
            val (bk, changed) = AutoManageCore.applyApprovedSourceProposal(root, prop)
            assertEquals(listOf("Main.kt"), changed)
            assertEquals("val v = 2", File(work, "Main.kt").readText())
            assertEquals("val v = 1", File(orig, "Main.kt").readText())

            AutoManageCore.rollback(root, "source", bk.id)
            assertEquals("val v = 1", File(work, "Main.kt").readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun websiteUpdaterUpdatesVersionAndChangelog() {
        val root = createTempDirectory("am_site").toFile()
        try {
            val site = AutoManageCore.workingSiteDir(root).apply { mkdirs() }
            File(site, "page.html").writeText("<html><head><meta name=\"description\" content=\"old\"></head><body><h1>AutoCut v0.8.0</h1><a href=\"/download/old.apk\">DL</a></body></html>")
            val prop = AutoManageCore.ApprovalGate.approve(
                AutoManageCore.UpdateProposal(
                    id = "s1", title = "Site", summary = "s",
                    bugsFound = emptyList(), improvements = emptyList(),
                    newVersion = "0.9.0", changelog = "Faster cuts",
                    fileEdits = emptyList(),
                    siteUpdate = AutoManageCore.SiteUpdateSpec("0.9.0", "Faster cuts", "New desc", "https://example.com/v090.apk")
                )
            )
            val (_, mod) = AutoManageCore.updateWebsiteFilesInPlace(root, prop)
            assertTrue(mod.contains("page.html"))
            val html = File(site, "page.html").readText()
            assertTrue(html.contains("v0.9.0"))
            assertTrue(html.contains("Faster cuts"))
            assertTrue(html.contains("https://example.com/v090.apk"))
        } finally {
            root.deleteRecursively()
        }
    }
}
