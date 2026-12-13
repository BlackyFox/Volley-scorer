plugins {
    // AGP 9 compile Kotlin lui-meme : le plugin org.jetbrains.kotlin.android
    // n'est plus requis, et l'appliquer provoque une erreur de double extension.
    id("com.android.application") version "9.5.3" apply false
}
