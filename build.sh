#!/bin/sh
# Plain-SDK build (no Gradle). Fill these three paths for your machine.
SDK=${SDK:-$HOME/android-sdk}
BT="$SDK/build-tools/35.0.0"
AJ="$SDK/platforms/android-35/android.jar"
JDK=${JDK:-$HOME/jdk-17}
LIBS="libs/bcprov-jdk15to18-1.78.1.jar:libs/bcutil-jdk15to18-1.78.1.jar:libs/bctls-jdk15to18-1.78.1.jar"

set -e
rm -rf build && mkdir -p build/res build/gen build/classes build/dex

"$BT/aapt2" compile --dir app/res -o build/res/res.zip
"$BT/aapt2" link -o build/base.apk -I "$AJ" --manifest AndroidManifest.xml \
    --min-sdk-version 24 --target-sdk-version 34 --java build/gen build/res/res.zip

"$JDK/bin/javac" -encoding UTF-8 -source 8 -target 8 -nowarn \
    -bootclasspath "$AJ" -classpath "$LIBS" \
    -d build/classes app/src/com/contour/router/*.java build/gen/com/contour/router/R.java

"$BT/d8" --min-api 24 --lib "$AJ" --output build/dex \
    $(find build/classes -name '*.class') \
    libs/bcprov-jdk15to18-1.78.1.jar libs/bcutil-jdk15to18-1.78.1.jar libs/bctls-jdk15to18-1.78.1.jar

cp build/base.apk build/app.apk
(cd build/dex && zip -q ../app.apk classes.dex)
"$BT/zipalign" -f -p 4 build/app.apk build/aligned.apk
# point --ks at your own keystore
"$BT/apksigner" sign --ks "${KS:-$HOME/debug.keystore}" --ks-pass pass:android --key-pass pass:android \
    --out build/contour.apk build/aligned.apk
echo "built build/contour.apk"
