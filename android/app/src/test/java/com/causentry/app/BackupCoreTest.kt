package com.causentry.app

import com.causentry.app.core.backup.BackupCore
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackupCoreTest {
    @Test
    fun inspectsV2AndLegacyWithoutThirdPartyBranding() {
        val v2 = BackupCore.inspectBackupJson(
            "\uFEFF{\"format\":\"causentry_backup\",\"version\":2,\"config\":{\"targets\":[\"com.gojek.app\"],\"systemCloak\":true,\"hideMode\":\"cloak\"}}"
        )
        assertTrue(v2.contains("\"ok\":true"))
        assertTrue(v2.contains("\"format\":\"Causentry v2\""))

        val legacy = BackupCore.inspectBackupJson(
            "{\"targets\":[\"com.a\"],\"templates\":{\"t\":[\"com.root\"]}}"
        )
        assertFalse(legacy.contains("HMA-OSS"))
        assertTrue(legacy.contains("\"ok\":true"))
        assertTrue(legacy.contains("\"format\":\"Legacy JSON\""))
        assertTrue(legacy.contains("\"hideTemplates\""))

        val err = BackupCore.inspectBackupJson("{\"foo\":1}")
        assertFalse(err.contains("HMA-OSS"))
        assertTrue(err.contains("\"ok\":false"))
    }

    @Test
    fun mergeModeUnionsTemplatesCloakAndStorageRules() {
        val current = """
            {
              "targets": ["com.a"],
              "apps": { "com.a": { "devOff": true, "mock": false, "isolate": false, "accOff": false, "hideTemplate": "Strict" } },
              "hideTemplates": { "Strict": ["com.root.a"] },
              "cloakPackages": ["com.root.a"],
              "storageRules": {
                "hiddenRootEntryNames": ["Magisk"],
                "hiddenRelativePaths": ["Download/Magisk.zip"]
              }
            }
        """.trimIndent()

        val imported = """
            {
              "targets": ["com.b"],
              "hideTemplates": { "Strict": ["com.root.b"] },
              "cloakPackages": ["com.root.b"],
              "storageRules": {
                "hiddenRootEntryNames": ["Causentry"],
                "hiddenRelativePaths": ["Download/Zygisk.zip"]
              }
            }
        """.trimIndent()

        val merged = BackupCore.mergeBackupConfigJson(current, imported, false)

        assertTrue(merged.contains("\"targets\":[\"com.a\",\"com.b\"]"))
        assertTrue(merged.contains("\"Strict\":[\"com.root.a\",\"com.root.b\"]"))
        assertTrue(merged.contains("\"cloakPackages\":[\"com.root.a\",\"com.root.b\"]"))
        assertTrue(merged.contains("\"hiddenRootEntryNames\":[\"Magisk\",\"Causentry\"]"))
        assertTrue(merged.contains("\"hiddenRelativePaths\":[\"Download/Magisk.zip\",\"Download/Zygisk.zip\"]"))
    }

    @Test
    fun replaceAllDoesNotLeakPreviousAppTemplate() {
        val current = """
            {
              "targets": ["com.a"],
              "apps": { "com.a": { "devOff": true, "mock": true, "isolate": true, "accOff": true, "hideTemplate": "OldTpl" } }
            }
        """.trimIndent()

        val imported = """
            {
              "targets": ["com.a"],
              "apps": { "com.a": { "devOff": true, "mock": false, "isolate": false, "accOff": false } }
            }
        """.trimIndent()

        val replaced = BackupCore.mergeBackupConfigJson(current, imported, true)
        assertFalse(replaced.contains("OldTpl"))
        assertFalse(replaced.contains("\"hideTemplate\""))
        assertTrue(replaced.contains("\"mock\":false"))
        assertTrue(replaced.contains("\"isolate\":false"))
    }
}
