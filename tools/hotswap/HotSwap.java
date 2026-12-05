import com.sun.jdi.Bootstrap;
import com.sun.jdi.ReferenceType;
import com.sun.jdi.VirtualMachine;
import com.sun.jdi.connect.AttachingConnector;
import com.sun.jdi.connect.Connector;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Pushes changed classes into a running game (`gradlew hotswap`): attaches to its debug port, and
 * for each class file in `from` whose bytes differ from the game's own (`running`: a copy of its
 * classes taken at launch and kept up by each swap), redefines it if the game has loaded it, then
 * copies it into `running` and into the folder the game loads classes from (so one not loaded yet
 * loads the new code). The JVM only takes changed method bodies: a class that gained or lost a
 * field or method, or changed its supertypes, is refused and needs a restart.
 *
 * Usage: java HotSwap.java <port> <from> <running> <game classes>
 */
public final class HotSwap {
    public static void main(String[] args) throws Exception {
        if (args.length != 4) {
            System.err.println("usage: HotSwap <port> <from> <running> <game classes>");
            System.exit(2);
        }
        String port = args[0];
        Path from = Path.of(args[1]), running = Path.of(args[2]), game = Path.of(args[3]);
        if (!Files.isDirectory(running)) {
            System.err.println("hotswap: no copy of the game's classes at " + running + " (launch it with runClient first)");
            System.exit(1);
        }
        List<Path> changed = new ArrayList<>();
        try (Stream<Path> files = Files.walk(from)) {
            for (Path f : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".class"))::iterator) {
                Path old = running.resolve(from.relativize(f).toString());
                if (!Files.exists(old) || !Arrays.equals(Files.readAllBytes(f), Files.readAllBytes(old))) changed.add(f);
            }
        }
        if (changed.isEmpty()) {
            System.out.println("hotswap: nothing changed");
            return;
        }
        VirtualMachine vm;
        try {
            vm = attach(port);
        } catch (IOException e) {
            System.err.println("hotswap: no game on port " + port + " (is it running?): " + e.getMessage());
            System.exit(1);
            return;
        }
        int swapped = 0, later = 0;
        List<String> refused = new ArrayList<>();
        try {
            for (Path f : changed) {
                String rel = from.relativize(f).toString().replace('\\', '/');
                String name = rel.substring(0, rel.length() - ".class".length()).replace('/', '.');
                byte[] bytes = Files.readAllBytes(f);
                List<ReferenceType> loaded = vm.classesByName(name);
                try {
                    if (!loaded.isEmpty()) {
                        Map<ReferenceType, byte[]> map = new HashMap<>();
                        for (ReferenceType t : loaded) map.put(t, bytes);
                        vm.redefineClasses(map);
                        swapped++;
                    } else {
                        later++;
                    }
                    for (Path dir : new Path[]{running, game}) {
                        Path dest = dir.resolve(rel);
                        if (dest.toAbsolutePath().normalize().equals(f.toAbsolutePath().normalize())) continue;
                        Files.createDirectories(dest.getParent());
                        Files.copy(f, dest, StandardCopyOption.REPLACE_EXISTING);
                    }
                } catch (UnsupportedOperationException | LinkageError e) {
                    refused.add(name + " (" + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage()) + ")");
                }
            }
        } finally {
            vm.dispose();
        }
        System.out.println("hotswap: " + swapped + " swapped live, " + later + " not loaded yet (they'll load the new code)");
        if (!refused.isEmpty()) {
            System.out.println("hotswap: these changed shape, so they need a restart:");
            for (String r : refused) System.out.println("  " + r);
            System.exit(1);
        }
    }

    private static VirtualMachine attach(String port) throws Exception {
        AttachingConnector c = Bootstrap.virtualMachineManager().attachingConnectors().stream()
                .filter(x -> x.name().equals("com.sun.jdi.SocketAttach")).findFirst().orElseThrow();
        Map<String, Connector.Argument> a = c.defaultArguments();
        a.get("hostname").setValue("127.0.0.1");
        a.get("port").setValue(port);
        return c.attach(a);
    }
}
