import java.security.KeyStore
import java.security.MessageDigest
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

/*
 * 릴리즈 서명 고정
 * - 지금까지 배포한 APK(v1.0.0~v1.2.0)와 같은 키로 서명해야 폰에서 "업데이트"로 설치된다.
 *   (키가 다르면 Android가 '패키지 충돌'로 설치를 거부함)
 * - 키 정보는 저장소에 올리지 않는 keystore.properties 에 둔다. (keystore.properties.example 참고)
 * - 키 파일이 없거나 지문이 다르면 릴리즈 빌드를 실패시켜, 다른 키로 서명된 APK가 배포되는 것을 막는다.
 */
val releaseCertSha256 = "471ffd6aee7cb16c9d738e4274da77b2987fc6f318bf754170aae4f920dcf713"
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

fun certSha256(storeFile: File, storePassword: String, alias: String): String? = runCatching {
    val ks = KeyStore.getInstance(KeyStore.getDefaultType())
    storeFile.inputStream().use { ks.load(it, storePassword.toCharArray()) }
    val cert = ks.getCertificate(alias) ?: return null
    MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { "%02x".format(it) }
}.getOrNull()

android {
    namespace = "com.example.screenaudiorecorder"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.screenaudiorecorder"
        // 시스템 오디오 캡처(AudioPlaybackCapture)는 Android 10(API 29)부터 지원
        minSdk = 29
        targetSdk = 35
        versionCode = 6
        versionName = "1.4.0"
    }

    val releaseSigningProblem: String? = run {
        val path = keystoreProps.getProperty("storeFile") ?: return@run "keystore.properties 가 없습니다."
        val store = file(path.replaceFirst("~", System.getProperty("user.home")))
        if (!store.exists()) return@run "키 파일이 없습니다: $store"
        val fp = certSha256(store, keystoreProps.getProperty("storePassword", ""), keystoreProps.getProperty("keyAlias", ""))
            ?: return@run "키를 열 수 없습니다 (비밀번호/alias 확인): $store"
        if (fp != releaseCertSha256) "기존 배포본과 다른 키입니다. 지문=$fp" else null
    }

    signingConfigs {
        if (releaseSigningProblem == null) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile").replaceFirst("~", System.getProperty("user.home")))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
}

// 릴리즈 빌드를 요청했는데 서명 키가 맞지 않으면 즉시 실패
gradle.taskGraph.whenReady {
    if (allTasks.any { it.name.contains("Release") && it.project == project }) {
        val problem = android.signingConfigs.findByName("release")
        if (problem == null) {
            throw GradleException(
                "릴리즈 서명 키가 설정되지 않았거나 기존 배포본과 다릅니다.\n" +
                    "keystore.properties.example 을 참고해 keystore.properties 를 만들고, " +
                    "기존 배포본과 같은 키(SHA-256 $releaseCertSha256)를 지정하세요."
            )
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
