The app needs three BouncyCastle jars here (they are not committed):

    bcprov-jdk15to18-1.78.1.jar
    bcutil-jdk15to18-1.78.1.jar
    bctls-jdk15to18-1.78.1.jar

Download from https://www.bouncycastle.org/download/bouncy-castle-java/ (1.78.1, jdk15to18 build).
They are only the fallback transport; the primary one is the hand-written Tls.java.
