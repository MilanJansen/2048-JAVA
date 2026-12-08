import java.io.*;
import java.nio.file.*;
import java.util.jar.*;

/** Packaging fallback for IntelliJ runtimes that include javac but omit the jar executable. */
public class PackageJar {
    public static void main(String[] args) throws Exception {
        Path classes = Path.of(args[0]);
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, "game.Main");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(Path.of(args[1])), manifest);
             var paths = Files.walk(classes)) {
            for (Path file : paths.filter(Files::isRegularFile).sorted().toList()) {
                out.putNextEntry(new JarEntry(classes.relativize(file).toString().replace('\\', '/')));
                Files.copy(file, out);
                out.closeEntry();
            }
        }
    }
}
