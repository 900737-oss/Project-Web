
package es.unizar.urlshortener.links

import java.nio.file.Files
import java.nio.file.Path

/**
 * Decodes PNG files downloaded from the Compose QR acceptance test.
 *
 * Arguments:
 *   expected-content png-file-1 png-file-2 ...
 */
object QrPngVerifier {

    @JvmStatic
    fun main(args: Array<String>) {
        require(args.size >= 2) {
            "Expected the QR content followed by at least one PNG file"
        }

        val expected = args.first()

        args.drop(1).forEach { fileName ->
            val path = Path.of(fileName)

            require(Files.isRegularFile(path)) {
                "PNG file does not exist: $path"
            }

            val decoded = decodeQr(Files.readAllBytes(path))

            check(decoded == expected) {
                "Unexpected QR content in $path. Expected '$expected', got '$decoded'"
            }

            println("PASS: $path decodes to the expected public URL")
        }
    }
}
