package com.newsreader

import android.content.ComponentName
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.XmlResourceParser
import androidx.test.core.app.ApplicationProvider
import com.newsreader.receiver.BootReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

/**
 * Release policy lives in the merged manifest, not in the source file alone: WorkManager must keep
 * contributing WAKE_LOCK after the app stops declaring it, storage permissions must be gone, and
 * backup must be explicit about what it carries. Robolectric reads the same merged manifest the
 * device installs, so these assertions run against what actually ships.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class, sdk = [34])
class ReleaseManifestPolicyTest {

    private val application: NewsReaderApplication = ApplicationProvider.getApplicationContext()

    @Test
    @Config(sdk = [28, 34])
    fun mergedManifestDropsStoragePermissionsButKeepsWorkManagerWakeLock() {
        val info = application.packageManager.getPackageInfo(application.packageName, PackageManager.GET_PERMISSIONS)
        val permissions = info.requestedPermissions.orEmpty().toSet()

        assertFalse("SAF needs no READ_EXTERNAL_STORAGE", permissions.contains(android.Manifest.permission.READ_EXTERNAL_STORAGE))
        assertFalse("SAF needs no WRITE_EXTERNAL_STORAGE", permissions.contains(android.Manifest.permission.WRITE_EXTERNAL_STORAGE))
        assertTrue(
            "WorkManager's merged WAKE_LOCK must survive removing the app's own declaration",
            permissions.contains(android.Manifest.permission.WAKE_LOCK)
        )
        assertTrue(permissions.contains(android.Manifest.permission.RECEIVE_BOOT_COMPLETED))
        assertTrue(permissions.contains(android.Manifest.permission.INTERNET))
    }

    @Test
    fun applicationForbidsCleartextAndKeepsBackupEnabled() {
        val flags = application.applicationInfo.flags
        assertEquals(
            "usesCleartextTraffic must be false",
            0,
            flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC
        )
        assertNotEquals("allowBackup must stay enabled", 0, flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
    }

    @Test
    fun bootReceiverIsNotExported() {
        val receiver = application.packageManager.getReceiverInfo(
            ComponentName(application, BootReceiver::class.java),
            0
        )
        assertFalse("only the system may reach the boot receiver", receiver.exported)
    }

    @Test
    fun backupRulesAreReferencedAndIncludeDatabaseAndPreferences() {
        assertNotEquals(
            "fullBackupContent must reference explicit rules",
            0,
            hiddenManifestInt("fullBackupContent")
        )
        // Robolectric's manifest parser does not populate dataExtractionRulesRes, so this one
        // reference is checked on the merged manifest the device actually installs. AGP nests that
        // file under a task-named directory that moves between releases, so it is located by search
        // rather than by a hardcoded path.
        val mergedManifest = findMergedManifest()
        assertTrue("merged manifest must exist under app/build/intermediates/merged_manifest", mergedManifest != null)
        assertTrue(
            "dataExtractionRules must reference explicit rules",
            mergedManifest!!.readText().contains("android:dataExtractionRules=\"@xml/data_extraction_rules\"")
        )

        val includes = parseIncludes("backup_rules")
        assertTrue(
            "cloud backup must include the Room database: $includes",
            includes.contains("database" to "newsreader_database")
        )
        assertTrue(
            "cloud backup must include the default preferences: $includes",
            includes.contains("sharedpref" to "${application.packageName}_preferences.xml")
        )
    }

    @Test
    fun dataExtractionRulesCoverCloudBackupAndDeviceTransferExplicitly() {
        val parser = xmlResource("data_extraction_rules")
        val cloud = mutableSetOf<Pair<String, String>>()
        val transfer = mutableSetOf<Pair<String, String>>()
        var section: String? = null
        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "cloud-backup", "device-transfer" -> section = parser.name
                    "include" -> if (section != null) {
                        val pair = parser.getAttributeValue(null, "domain") to parser.getAttributeValue(null, "path")
                        if (section == "cloud-backup") cloud.add(pair) else transfer.add(pair)
                    }
                }
                XmlPullParser.END_TAG -> if (parser.name == "cloud-backup" || parser.name == "device-transfer") section = null
            }
            parser.next()
        }
        parser.close()

        for ((name, includes) in listOf("cloud-backup" to cloud, "device-transfer" to transfer)) {
            assertTrue(
                "$name must include the Room database: $includes",
                includes.contains("database" to "newsreader_database")
            )
            assertTrue(
                "$name must include the default preferences: $includes",
                includes.contains("sharedpref" to "${application.packageName}_preferences.xml")
            )
        }
    }

    @Test
    fun networkSecurityConfigForbidsCleartextAndTrustsOnlySystemCas() {
        val parser = xmlResource("network_security_config")
        var sawBaseConfig = false
        var sawSystemTrust = false
        var sawDomainConfig = false
        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "base-config" -> {
                        sawBaseConfig = true
                        assertEquals(
                            "base-config must forbid cleartext",
                            "false",
                            parser.getAttributeValue(null, "cleartextTrafficPermitted")
                        )
                    }
                    "certificates" -> if (parser.getAttributeValue(null, "src") == "system") sawSystemTrust = true
                    "domain-config" -> sawDomainConfig = true
                }
            }
            parser.next()
        }
        parser.close()

        assertTrue("a base-config is required", sawBaseConfig)
        assertTrue("only system CAs may be trusted", sawSystemTrust)
        assertFalse("no per-domain exceptions may weaken the policy", sawDomainConfig)
    }

    // fullBackupContent is @hide in the SDK stubs but present in the framework Robolectric runs,
    // and the manifest parser populates it from the merged manifest exactly as the platform does.
    private fun hiddenManifestInt(fieldName: String): Int =
        ApplicationInfo::class.java.getField(fieldName).getInt(application.applicationInfo)

    /**
     * The debug merged manifest, located by walking the merged-manifest output directory. The newest
     * file wins so a leftover from an older AGP layout cannot satisfy the assertions above.
     */
    private fun findMergedManifest(): java.io.File? =
        java.io.File("build/intermediates/merged_manifest")
            .walkTopDown()
            .filter { it.name == "AndroidManifest.xml" && "debug" in it.path.replace('\\', '/').split('/') }
            .maxByOrNull { it.lastModified() }

    private fun parseIncludes(resourceName: String): Set<Pair<String, String>> {
        val parser = xmlResource(resourceName)
        val includes = mutableSetOf<Pair<String, String>>()
        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "include") {
                includes.add(parser.getAttributeValue(null, "domain") to parser.getAttributeValue(null, "path"))
            }
            parser.next()
        }
        parser.close()
        return includes
    }

    private fun xmlResource(name: String): XmlResourceParser {
        val id = application.resources.getIdentifier(name, "xml", application.packageName)
        assertNotEquals("res/xml/$name.xml must exist", 0, id)
        return application.resources.getXml(id)
    }
}