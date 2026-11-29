plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

fun cfg(name: String, default: String? = null): String =
    (project.findProperty(name) as String?)?.trim()?.takeIf { it.isNotEmpty() }
        ?: default
        ?: throw GradleException("Missing build property -P$name (see gradle.properties)")

fun String.javaLiteral(): String =
    "\"" + replace("\\", "\\\\").replace("\"", "\\\"") + "\""

android {
    namespace = "com.example.expensesplitter"
    compileSdk = 35

    defaultConfig {
        applicationId = cfg("expense.applicationId", "com.example.expensesplitter")
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"

        buildConfigField("String", "SETUP_TAB", cfg("expense.setupTab", "Setup").javaLiteral())
        buildConfigField("String", "PARTICIPANTS_RANGE", cfg("expense.participantsRange", "A2:A").javaLiteral())
        buildConfigField("String", "CURRENCY_CELL", cfg("expense.currencyCell", "E2").javaLiteral())
        buildConfigField("String", "TRACKER_TAB", cfg("expense.trackerTab", "Travel Expense/Settlement Tracker").javaLiteral())
        buildConfigField("String", "CURRENCY_OVERRIDE", cfg("expense.currencyCode", "-").let { if (it == "-") "" else it }.javaLiteral())
        buildConfigField("String", "EXCLUDED_NAME_PATTERN", cfg("expense.excludedNamePattern", "(?i)^person\\s+[a-z0-9]{1,2}$").javaLiteral())
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    // Google authorization (OAuth scope consent) and Task -> coroutine bridge
    implementation("com.google.android.gms:play-services-auth:21.3.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
}
