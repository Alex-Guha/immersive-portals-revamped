// Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
// The Java half of scripts/roxy-voxy.py, which runs it with Roxy's jar and our compile classpath (ASM, Gson, FML).

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.InputStreamReader;
import java.io.Reader;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class RoxyVoxy {
    public static void main(String[] args) throws Exception {
        if (args.length == 3 && args[0].equals("patch")) {
            patch(Path.of(args[1]), Path.of(args[2]));
        }
        else if (args.length == 2 && args[0].equals("calls")) {
            calls(Path.of(args[1]));
        }
        else {
            throw new IllegalArgumentException("patch <voxy.jar> <out.jar> | calls <patched.jar>");
        }
    }

    /** What Roxy does to Voxy's jar when the game starts. */
    private static void patch(Path voxy, Path out) throws Exception {
        JsonObject metadata;
        try (ZipFile zip = new ZipFile(voxy.toFile());
             Reader reader = new InputStreamReader(zip.getInputStream(zip.getEntry("fabric.mod.json")), StandardCharsets.UTF_8)) {
            metadata = JsonParser.parseReader(reader).getAsJsonObject();
        }
        Method patchJar = Class.forName("net.rasanovum.roxy.loader.RoxyFabricModReader")
            .getDeclaredMethod("patchJar", Path.class, JsonObject.class);
        patchJar.setAccessible(true);
        try {
            Files.copy((Path) patchJar.invoke(null, voxy, metadata), out, StandardCopyOption.REPLACE_EXISTING);
        }
        catch (InvocationTargetException e) {
            throw new IllegalStateException("Roxy could not patch Voxy", e.getCause());
        }
    }

    /** Every call from Voxy's classes into Roxy's, one "class#method -> RoxyClass.method" per line, sorted. */
    private static void calls(Path jar) throws Exception {
        TreeSet<String> lines = new TreeSet<>();
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            for (var entries = zip.entries(); entries.hasMoreElements(); ) {
                ZipEntry entry = entries.nextElement();
                if (!entry.getName().startsWith("me/cortex/voxy/") || !entry.getName().endsWith(".class")) {
                    continue;
                }
                ClassNode node = new ClassNode();
                new ClassReader(zip.getInputStream(entry).readAllBytes()).accept(node, ClassReader.SKIP_DEBUG);
                for (MethodNode method : node.methods) {
                    Map<String, Integer> counts = new TreeMap<>();
                    for (AbstractInsnNode instruction : method.instructions) {
                        if (instruction instanceof MethodInsnNode call && call.owner.startsWith("net/rasanovum/")) {
                            counts.merge(call.owner.substring(call.owner.lastIndexOf('/') + 1) + "." + call.name, 1, Integer::sum);
                        }
                    }
                    counts.forEach((call, count) -> lines.add(
                        node.name.substring("me/cortex/voxy/".length()).replace('/', '.') + "#" + method.name + " -> " + call
                            + (count > 1 ? " x" + count : "")));
                }
            }
        }
        lines.forEach(System.out::println);
    }
}
