buildscript {
    dependencies {
        constraints {
            // Use patched versions of AGP's transitive dependencies on the build classpath.
            add("classpath", "com.google.guava:guava:33.8.0-jre")
            add("classpath", "org.bouncycastle:bcpkix-jdk18on:1.87")
            add("classpath", "org.bouncycastle:bcprov-jdk18on:1.87")
            add("classpath", "org.apache.commons:commons-lang3:3.22.0")
            add("classpath", "org.apache.httpcomponents:httpclient:4.5.14")
            add("classpath", "org.bitbucket.b_c:jose4j:0.9.7")
            add("classpath", "org.jdom:jdom2:2.0.6.1")
        }
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.parcelize) apply false
    alias(libs.plugins.compose.compiler) apply false
}

val androidToolConstraints = buildscript.configurations["classpath"].dependencyConstraints
subprojects {
    // AGP resolves the Lint tool separately from the buildscript classpath.
    configurations.matching { it.name == "androidLintTool" }.configureEach {
        dependencyConstraints.addAll(androidToolConstraints)
    }
}
