package com.awesomeshot5051.easyfarms;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.stream.Stream;

/** Shared helpers: where the mod's files are, and a one-time bootstrap of vanilla's registries. */
final class TestSupport {
    static final Path ROOT = Path.of(System.getProperty("easyfarms.root", "."));
    static final Path COMMON = ROOT.resolve("common/src");
    /** Everything that ends up in the jar's data/ and assets/. */
    static final List<Path> RESOURCE_DIRS = List.of(COMMON.resolve("main/resources"), COMMON.resolve("generated/resources"), COMMON.resolve("generated_server/resources"));
    private static boolean booted;

    private TestSupport() {
    }

    /** Vanilla's registries (items, blocks, entity types, fluids...), once per JVM. */
    static synchronized void boot() {
        if (booted) return;
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        booted = true;
    }

    static Properties gradleProperties() {
        Properties p = new Properties();
        try (var in = Files.newBufferedReader(ROOT.resolve("gradle.properties"))) {
            p.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return p;
    }

    static JsonElement json(Path file) {
        try (var in = Files.newBufferedReader(file)) {
            return JsonParser.parseReader(in);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot parse " + ROOT.relativize(file) + ": " + e.getMessage(), e);
        }
    }

    static JsonObject object(Path file) {
        return json(file).getAsJsonObject();
    }

    /** All files under {@code relative} (for example "data/easy_farms/recipe") in every resource folder, with the given extension. */
    static List<Path> files(String relative, String extension) {
        return RESOURCE_DIRS.stream().map(d -> d.resolve(relative)).filter(Files::isDirectory).flatMap(dir -> {
            try (Stream<Path> s = Files.walk(dir)) {
                return s.filter(Files::isRegularFile).filter(f -> f.toString().endsWith(extension)).toList().stream();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }).sorted().toList();
    }

    /** The resource as the game would find it: first in the mod's own folders, then on the classpath (vanilla's jar). */
    static boolean resourceExists(String path) {
        for (Path dir : RESOURCE_DIRS) if (Files.isRegularFile(dir.resolve(path))) return true;
        return TestSupport.class.getClassLoader().getResource(path) != null;
    }

    static JsonObject readResource(String path) {
        for (Path dir : RESOURCE_DIRS) if (Files.isRegularFile(dir.resolve(path))) return object(dir.resolve(path));
        try (var in = TestSupport.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) return null;
            return JsonParser.parseReader(new java.io.InputStreamReader(in)).getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
