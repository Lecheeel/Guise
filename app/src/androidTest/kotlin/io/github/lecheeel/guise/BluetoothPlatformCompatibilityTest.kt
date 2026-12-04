package io.github.lecheeel.guise

import android.bluetooth.le.ScanSettings
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dalvik.system.DexClassLoader
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.function.Predicate

@RunWith(AndroidJUnit4::class)
class BluetoothPlatformCompatibilityTest {
    @Test
    fun installedSystemBluetoothStackExposesTheHookedScanDispatchLayout() {
        assumeTrue("Bluetooth scan dispatch layout is supported on Android 14 and newer", Build.VERSION.SDK_INT >= 34)

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val bluetoothPackage = context.packageManager.queryIntentServices(
            Intent("android.bluetooth.IBluetooth"),
            PackageManager.MATCH_SYSTEM_ONLY,
        ).firstOrNull()?.serviceInfo?.packageName
        assumeTrue("An installed system Bluetooth adapter service is available", bluetoothPackage != null)
        val bluetoothInfo = context.packageManager.getApplicationInfo(checkNotNull(bluetoothPackage), 0)
        val loader = DexClassLoader(
            bluetoothInfo.sourceDir,
            context.codeCacheDir.absolutePath,
            bluetoothInfo.nativeLibraryDir,
            context.classLoader,
        )

        val resultSignature = arrayOf<Class<*>?>(
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java,
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
            ByteArray::class.java, String::class.java,
        )
        val dispatchClass = if (Build.VERSION.SDK_INT == 34) {
            loader.loadClass("com.android.bluetooth.gatt.GattService")
        } else {
            val adapterClass = loader.loadClass("com.android.bluetooth.btservice.AdapterService")
            val adapterGetter = adapterClass.declaredMethods.firstOrNull {
                it.name == "getAdapterService" && Modifier.isStatic(it.modifiers) && it.parameterCount == 0
            }
            assertNotNull("AdapterService.getAdapterService()", adapterGetter)
            assertTrue("AdapterService getter returns its class", adapterGetter?.returnType == adapterClass)

            val controllerClass = loader.loadClass("com.android.bluetooth.le_scan.ScanController")
            val controllerField = adapterClass.findField("mScanController")
            assertTrue("AdapterService owns the active ScanController", controllerField.type == controllerClass)
            val directDispatch = controllerClass.findScanDispatch("onScanResult", resultSignature) != null &&
                controllerClass.findScanDispatch("onScanResultInternal", resultSignature) != null &&
                runCatching { controllerClass.findField("mScanManager") }.isSuccess
            if (directDispatch) {
                controllerClass
            } else {
                val helperGetter = controllerClass.declaredMethods.firstOrNull {
                    it.name == "getTransitionalScanHelper" && it.parameterCount == 0 &&
                        it.returnType.name == "com.android.bluetooth.le_scan.TransitionalScanHelper"
                }
                assertNotNull("ScanController scan-helper getter", helperGetter)
                loader.loadClass("com.android.bluetooth.le_scan.TransitionalScanHelper")
            }
        }
        println("Android ${Build.VERSION.SDK_INT} Bluetooth service $bluetoothPackage dispatches in ${dispatchClass.name}")

        assertTrue("regular scan result dispatch", dispatchClass.findScanDispatch("onScanResult", resultSignature) != null)
        assertTrue("filtered scan result dispatch", dispatchClass.findScanDispatch("onScanResultInternal", resultSignature) != null)

        val scanManagerField = dispatchClass.findField("mScanManager")
        val queueGetter = scanManagerField.type.declaredMethods.firstOrNull {
            it.name == "getRegularScanQueue" && it.parameterCount == 0 &&
                Collection::class.java.isAssignableFrom(it.returnType)
        }
        assertNotNull("ScanManager.getRegularScanQueue()", queueGetter)

        val fullBatch = dispatchClass.declaredMethods.firstOrNull {
            it.name == "deliverBatchScan" && it.parameterCount == 2 &&
                it.parameterTypes[1] == Set::class.java && it.returnType == Void.TYPE
        }
        assertNotNull("full batch delivery", fullBatch)
        val clientClass = checkNotNull(fullBatch).parameterTypes[0]
        assertTrue("client scanner ID", clientClass.findIntField("scannerId", "mScannerId") != null)
        assertTrue("client disavow-location flag", clientClass.findBooleanField("hasDisavowedLocation", "mHasDisavowedLocation") != null)
        assertTrue("client settings", clientClass.findField("settings", "mSettings").type == ScanSettings::class.java)
        assertTrue("client device associations", clientClass.findField("associatedDevices", "mAssociatedDevices").type == List::class.java)
        assertTrue("location denylist", dispatchClass.findField("mLocationDenylistPredicate").type == Predicate::class.java)

        val clientMethods = generateSequence(dispatchClass) { it.superclass }.flatMap { it.declaredMethods.asSequence() }
        assertTrue("scan result permission check", clientMethods.any {
            it.name == "hasScanResultPermission" && it.parameterCount == 1 &&
                it.parameterTypes[0] == clientClass && it.returnType == Boolean::class.javaPrimitiveType
        })
        assertTrue("scan filter check", clientMethods.any {
            it.name == "matchesFilters" && it.parameterTypes.size in 2..3 &&
                it.parameterTypes[0] == clientClass && it.parameterTypes[1] == android.bluetooth.le.ScanResult::class.java &&
                (it.parameterCount == 2 || it.parameterTypes[2] == String::class.java) &&
                (it.returnType == Boolean::class.javaPrimitiveType || it.returnType.hasBooleanMatchGetter())
        })

        val trackingFactory = dispatchClass.declaredMethods.firstOrNull {
            it.name == "createOnTrackAdvFoundLostObject" && it.parameterCount == 13 &&
                it.returnType.simpleName == "AdvtFilterOnFoundOnLostInfo"
        }
        assertNotNull("found/lost event factory", trackingFactory)
        assertTrue("found/lost event delivery", clientMethods.any {
            it.name == "onTrackAdvFoundLost" && it.parameterCount == 1 &&
                it.parameterTypes[0] == trackingFactory?.returnType
        })

        val batchSignature = arrayOf(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, ByteArray::class.java)
        assertTrue("batch parser", dispatchClass.declaredMethods.any {
            it.name == "parseBatchScanResults" && it.parameterTypes.contentEquals(batchSignature) && it.returnType == Set::class.java
        })
    }

    private fun Class<*>.findScanDispatch(name: String, signature: Array<Class<*>?>): Method? =
        generateSequence(this) { it.superclass }
            .flatMap { it.declaredMethods.asSequence() }
            .firstOrNull { it.name == name && it.returnType == Void.TYPE && it.parameterTypes.contentEquals(signature) }

    private fun Class<*>.findField(vararg names: String): Field =
        names.firstNotNullOfOrNull { name ->
            generateSequence(this) { it.superclass }.firstNotNullOfOrNull { type ->
                runCatching { type.getDeclaredField(name) }.getOrNull()
            }
        } ?: error("${this.name} is missing ${names.joinToString()}")

    private fun Class<*>.findBooleanField(vararg names: String): Field? =
        runCatching { findField(*names) }.getOrNull()?.takeIf { it.type == Boolean::class.javaPrimitiveType }

    private fun Class<*>.findIntField(vararg names: String): Field? =
        runCatching { findField(*names) }.getOrNull()?.takeIf { it.type == Int::class.javaPrimitiveType }

    private fun Class<*>.hasBooleanMatchGetter(): Boolean =
        generateSequence(this) { it.superclass }
            .flatMap { it.declaredMethods.asSequence() }
            .any {
                it.name == "getMatches" && it.parameterCount == 0 &&
                    it.returnType == Boolean::class.javaPrimitiveType
            }
}
