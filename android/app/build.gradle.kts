import java.util.Properties

plugins {
  id("com.android.application")
  id("org.jetbrains.kotlin.android")
}

/*
 * Release signing, read from a file that is never committed.
 *
 * The keystore and its passwords live in `keystore/`, mode 600, outside version
 * control. Losing that file means every future build is a *different* app as
 * far as Android is concerned — it cannot be installed as an update over this
 * one, and on Play it cannot be published to the same listing at all. Back it
 * up somewhere other than this machine.
 *
 * The block is conditional so a checkout without the keystore still builds a
 * debug APK rather than failing to configure.
 */
val keystoreProps = Properties().apply {
  val f = rootProject.file("keystore/keystore.properties")
  if (f.exists()) f.inputStream().use { load(it) }
}
val hasSigning = keystoreProps.getProperty("storeFile") != null

android {
  namespace = "net.brawlzone.bubble"
  compileSdk = 36

  defaultConfig {
    applicationId = "net.brawlzone.bubble"
    minSdk = 26
    /*
     * Android 16. Google Play refuses new apps and updates that target less
     * since 2026-08-31. Targeting 35+ also makes the launcher screen draw edge
     * to edge (see MainActivity.fitSystemBars).
     */
    targetSdk = 36
    versionCode = 76
    versionName = "2.7.1"

    // The launcher name. The test build (qa, below) overrides it so it can sit
    // next to the real app on the same phone without looking identical.
    manifestPlaceholders["appLabel"] = "@string/app_name"

    /*
     * Where the panel is served from. The site, always, in a release; a
     * debug build accepts `-PpanelOrigin=http://10.0.2.2:3000` so the panel
     * running on a laptop's `next dev` can be driven from an emulator before
     * anything is deployed. The bridge is the only contract between the two
     * halves, and this is the only way to test both halves of a change to it
     * without shipping one of them first.
     */
    buildConfigField("String", "PANEL_ORIGIN", "\"https://brawlzone.net\"")

    /*
     * AdMob (1.46, Play build only). Google's own sample IDs everywhere but a
     * release, so a debug or test build can never show, or be clicked on, a
     * real ad: AdMob counts that against the account. The release block below
     * sets the real ones; neither is a secret, both ship in the app.
     */
    manifestPlaceholders["admobAppId"] = "ca-app-pub-3940256099942544~3347511713"
    buildConfigField("String", "BANNER_UNIT", "\"ca-app-pub-3940256099942544/9214589741\"")
    // The rewarded video (1.47): Google's sample unit outside a release.
    buildConfigField("String", "REWARDED_UNIT", "\"ca-app-pub-3940256099942544/5224354917\"")
    // The daily gift's rewarded interstitial (1.48, Gifts): Google's sample unit outside a release.
    buildConfigField("String", "GIFT_UNIT", "\"ca-app-pub-3940256099942544/5354046379\"")
    // The ad card inside Games and Season (2.1, NativeCard): Google's sample unit outside a release.
    buildConfigField("String", "NATIVE_UNIT", "\"ca-app-pub-3940256099942544/2247696110\"")
    // The full-screen ad at a pause (2.3, Ads.between): Google's sample interstitial outside a release.
    buildConfigField("String", "BETWEEN_UNIT", "\"ca-app-pub-3940256099942544/1033173712\"")
  }

  /*
   * Two builds of the same app, same package and same key, so either one
   * installs as an update over the other (1.30).
   *
   * `site` is the APK served from brawlzone.net: it fetches its own updates,
   * because nothing else will tell a sideloaded install a new version exists.
   * `play` is what goes to Google Play, whose policy forbids an app updating
   * itself by any route but Play's -- so it has no updater and does not ask
   * for REQUEST_INSTALL_PACKAGES (removed in src/play/AndroidManifest.xml),
   * and it tells the panel so, which then leaves updates to Play.
   *
   *   ./gradlew assembleSiteRelease   # the APK for the site
   *   ./gradlew bundlePlayRelease     # the .aab for Google Play
   */
  flavorDimensions += "store"
  productFlavors {
    create("site") {
      dimension = "store"
      buildConfigField("String", "STORE", "\"site\"")
    }
    create("play") {
      dimension = "store"
      buildConfigField("String", "STORE", "\"play\"")
    }
  }

  buildTypes {
    debug {
      val origin = (project.findProperty("panelOrigin") as String?) ?: "https://brawlzone.net"
      buildConfigField("String", "PANEL_ORIGIN", "\"$origin\"")
    }
  }

  signingConfigs {
    /*
     * The side-by-side test build (1.40). Its keystore is committed on
     * purpose: it signs nothing but `net.brawlzone.bubble.test`, which can
     * never update or impersonate the real app, and a fixed key is what lets
     * one test build install over the previous one.
     */
    create("qa") {
      storeFile = rootProject.file("qa.keystore")
      storePassword = "bubbletest"
      keyAlias = "qa"
      keyPassword = "bubbletest"
    }
    if (hasSigning) {
      create("release") {
        storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
        storePassword = keystoreProps.getProperty("storePassword")
        keyAlias = keystoreProps.getProperty("keyAlias")
        keyPassword = keystoreProps.getProperty("keyPassword")
      }
    }
  }

  buildTypes {
    release {
      /*
       * R8 on since 1.48 (62): Google Play flagged 0% obfuscation, fix by
       * Feb 2027. It was off while the app was also a sideloaded APK with no
       * crash reports, where an R8 break would surface only on phones. The
       * app is Play-only now, and the bundle carries R8's mapping, so Play's
       * crash reports show real names. The web pages' bridges keep their
       * method names (proguard-rules.pro). qa inherits this through
       * initWith, so the test APK runs exactly what ships.
       */
      isMinifyEnabled = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      if (hasSigning) signingConfig = signingConfigs.getByName("release")
      // The real AdMob app and its one banner (1.46).
      manifestPlaceholders["admobAppId"] = "ca-app-pub-9381565116085110~9819416082"
      buildConfigField("String", "BANNER_UNIT", "\"ca-app-pub-9381565116085110/8599889090\"")
      // The real rewarded unit (1.47, "Pass x2 XP", made by the owner
      // 2026-12-03). One unit for every reward (2x XP, the Prism ring, a
      // friend place); the app's own app_rewarded counts say which.
      buildConfigField("String", "REWARDED_UNIT", "\"ca-app-pub-9381565116085110/6470944422\"")
      // The daily gift (1.48): a rewarded interstitial unit of its own
      // ("DailyGift", made by the owner 2026-12-11, in the app since 1.52).
      // Empty = the automatic offer stays off and the Home gift card plays the
      // rewarded unit above instead.
      buildConfigField("String", "GIFT_UNIT", "\"ca-app-pub-9381565116085110/3824641340\"")
      // The ad card in Games and Season (2.1): the owner's "Bubble card" unit,
      // made 2026-12-16. Empty = no card, and the banner stays everywhere.
      buildConfigField("String", "NATIVE_UNIT", "\"ca-app-pub-9381565116085110/6645478862\"")
      // The full-screen ad at a pause (2.3, Ads.between): the owner's "Between"
      // interstitial unit, made 2026-12-17. Empty = none.
      buildConfigField("String", "BETWEEN_UNIT", "\"ca-app-pub-9381565116085110/7135970434\"")
    }
    /*
     * "Bubble Test" (1.40): a release build under its own package and name,
     * built by GitHub Actions (.github/workflows/bubble-test-apk.yml) so a
     * change can be tried on a phone without uninstalling the real app.
     *
     *   ./gradlew assemblePlayQa   # what the workflow builds
     */
    create("qa") {
      initWith(getByName("release"))
      applicationIdSuffix = ".test"
      // Only for the emulator check of an app branch (bubble-wip.yml): its made-up
      // players go in without root, on an image with the real Play Store.
      isDebuggable = findProperty("bubbleCheck") == "1"
      versionNameSuffix = "-test"
      signingConfig = signingConfigs.getByName("qa")
      manifestPlaceholders["appLabel"] = "Bubble Test"
      matchingFallbacks += listOf("release")
      // Back to Google's sample ad IDs: a test build never shows a real ad.
      manifestPlaceholders["admobAppId"] = "ca-app-pub-3940256099942544~3347511713"
      buildConfigField("String", "BANNER_UNIT", "\"ca-app-pub-3940256099942544/9214589741\"")
      buildConfigField("String", "REWARDED_UNIT", "\"ca-app-pub-3940256099942544/5224354917\"")
      buildConfigField("String", "GIFT_UNIT", "\"ca-app-pub-3940256099942544/5354046379\"")
      buildConfigField("String", "NATIVE_UNIT", "\"ca-app-pub-3940256099942544/2247696110\"")
      buildConfigField("String", "BETWEEN_UNIT", "\"ca-app-pub-3940256099942544/1033173712\"")
    }
  }
  /*
   * Every language in every APK. The app switches language itself (AppLang),
   * so a bundle split by the device locale would ship without the one the
   * player picks. Only matters if this is ever uploaded as an app bundle.
   */
  bundle { language { enableSplit = false } }

  // BuildConfig.VERSION_CODE is how the panel learns which build is asking.
  buildFeatures { buildConfig = true }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  // Unit tests run on the JVM; this keeps the stubbed android.jar from
  // throwing on the handful of platform calls a test touches indirectly.
  testOptions { unitTests.isReturnDefaultValues = true }
}

/*
 * Kotlin 2.2 (1.46): play-services-ads 25.5 is compiled with Kotlin 2.3, which
 * only a 2.2+ compiler can read, and 2.2 refuses the old kotlinOptions block.
 */
kotlin {
  compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
  /*
   * 2.4: the draft reader's recognition (DraftCore, DraftLayout), a plain JVM
   * module so `./gradlew :core:test` can run it against real draft captures.
   */
  implementation(project(":core"))
  testImplementation("junit:junit:4.13.2")
  implementation("androidx.core:core-ktx:1.13.1")
  implementation("androidx.appcompat:appcompat:1.7.0")
  // Pull down to refresh on the app screen (1.45).
  implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
  /*
   * Google Play's in-app review and in-app update (1.40). Play build only:
   * the site APK is not installed from Play, and both would do nothing there
   * but add Google's libraries to an app that promises not to need them.
   */
  "playImplementation"("com.google.android.play:review:2.0.2")
  "playImplementation"("com.google.android.play:app-update:2.1.0")
  // Friend invites (1.42): a code in the Play install referrer, read once on first open.
  "playImplementation"("com.android.installreferrer:installreferrer:2.2")
  /*
   * Ads and "Remove ads forever" (1.46), Play build only: the AdMob banner,
   * Google's consent message for it (UMP) and Play Billing for the one-time
   * purchase. The ads SDK needs Kotlin 2.2+ (it is compiled with 2.3).
   */
  "playImplementation"("com.google.android.gms:play-services-ads:25.5.0")
  "playImplementation"("com.google.android.ump:user-messaging-platform:4.0.0")
  "playImplementation"("com.android.billingclient:billing:8.3.0")
}
