package app.antigemlite

fun interface Sink { fun token(t: String): Boolean }

object Native {
    init { System.loadLibrary("antilite") }
    external fun chat(url: String, key: String, body: String, sink: Sink): String
    external fun shellStart(home: String)
    external fun shellWrite(line: String)
    external fun shellRead(): ByteArray
}
