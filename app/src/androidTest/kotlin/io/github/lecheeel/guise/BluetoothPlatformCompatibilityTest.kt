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
        assumeTrue("Bluetooth scan dispatch layout is supported on Android 15 and newer", Build.VERSION.SDK_INT >= 35)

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

        val adapterClass = loader.loadClass("com.android.bluetooth.btservice.AdapterService")
        val adapterGetter = adapterClass.declaredMethods.firstOrNull {
            it.name == "getAdapterService" && Modifier.isStatic(it.modifiers) && it.parameterCount == 0
        }
        assertNotNull("AdapterService.getAdapterService()", adapterGetter)
        assertTrue("AdapterService getter returns its class", adapterGetter?.returnType == adapterClass)

        val controllerClass = loader.loadClass("com.android.bluetooth.le_scan.ScanController")
        val controllerField = adapterClass.findField("mScanController")
        assertTrue("AdapterService owns the active ScanController", controllerField.type == controllerClass)
        val resultSignature = arrayOf<Class<*>?>(
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java,
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
            ByteArray::class.java, String::class.java,
        )
        val directDispatch = controllerClass.findScanDispatch("onScanResult", resultSignature) != null &&
            controllerClass.findScanDispatch("onScanResultInternal", resultSignature) != null &&
            runCatching { controllerClass.findField("mScanManager") }.isSuccess
        val dispatchClass = if (directDispatch) {
            controllerClass
        } else {
            val helperGetter = controllerClass.declaredMethods.firstOrNull {
                it.name == "getTransitionalScanHelper" && it.parameterCount == 0 &&
                    it.returnType.name == "com.android.bluetooth.le_scan.TransitionalScanHelper"
            }
            assertNotNull("ScanController scan-helper getter", helperGetter)
            loader.loadClass("com.android.bluetooth.le_scan.TransitionalScanHelper")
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

        val clientClass = dispatchClass.declaredClasses.firstOrNull { it.simpleName == "ScanClient" }
            ?: loader.loadClass("com.android.bluetooth.le_scan.ScanClient")
        assertTrue("client disavow-location flag", clientClass.findBooleanField("hasDisavowedLocation", "mHasDisavowedLocation") != null)
        assertTrue("client settings", clientClass.findField("settings", "mSettings").type == ScanSettings::class.java)
        assertTrue("location denylist", dispatchClass.findField("mLocationDenylistPredicate").type == Predicate::class.java)

        val batchSignature = arrayOf(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, ByteArray::class.java)
        assertTrue("batch parser", dispatchClass.declaredMethods.any {
            it.name == "parseBatchScanResults" && it.parameterTypes.contentEquals(batchSignature) && it.returnType == Set::class.java
        })
        assertTrue("full batch delivery", dispatchClass.declaredMethods.any {
            it.name == "deliverBatchScan" && it.parameterCount == 2 && it.parameterTypes[1] == Set::class.java && it.returnType == Void.TYPE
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
}
