package com.awesomeshot5051.easyfarms;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The build files and loader metadata agree on one Minecraft version and one mod version. */
class MetadataTest {
    private final Properties props = TestSupport.gradleProperties();

    @Test
    void minecraftVersionIs26_4() {
        assertEquals("26.4", props.getProperty("minecraft_version"));
        assertEquals("26.4", System.getProperty("easyfarms.minecraft_version"));
    }

    @Test
    void neoForgeBuildMatchesMinecraft() {
        assertTrue(props.getProperty("neo_version").startsWith("26.4."), "neo_version " + props.getProperty("neo_version"));
        assertTrue(props.getProperty("neoform_version").startsWith("26.4"), "neoform_version " + props.getProperty("neoform_version"));
    }

    @Test
    void fabricBuildMatchesMinecraft() {
        assertTrue(props.getProperty("fabric_api_version").endsWith("+26.4"), "fabric_api_version " + props.getProperty("fabric_api_version"));
        assertTrue(props.getProperty("jade_fabric_version").contains("26.4"), "jade_fabric_version");
        assertTrue(props.getProperty("jade_neoforge_version").contains("26.4"), "jade_neoforge_version");
    }

    @Test
    void minecraftVersionRangeAllows26_4AndNot26_3() {
        String range = props.getProperty("minecraft_version_range");
        assertTrue(range.startsWith("[26.4"), range);
        assertTrue(!range.contains("26.3"), range);
    }

    @Test
    void fabricModJsonMatchesTheBuild() {
        JsonObject o = TestSupport.object(TestSupport.ROOT.resolve("fabric/src/main/resources/fabric.mod.json"));
        assertEquals("easy_farms", o.get("id").getAsString());
        assertEquals("${version}", o.get("version").getAsString(), "the version is filled in by the build");
        String minecraft = o.getAsJsonObject("depends").get("minecraft").getAsString();
        assertTrue(minecraft.contains("26.4"), "fabric.mod.json depends on minecraft " + minecraft);
    }

    @Test
    void neoForgeModsTomlUsesTheBuildVariables() throws Exception {
        String toml = Files.readString(TestSupport.ROOT.resolve("neoforge/src/main/resources/META-INF/neoforge.mods.toml"));
        assertTrue(toml.contains("${minecraft_version_range}"), "minecraft range comes from gradle.properties");
        assertTrue(toml.contains("${neo_version}"));
    }

    @Test
    void modIdAndVersionAreSet() {
        assertEquals("easy_farms", props.getProperty("mod_id"));
        assertTrue(props.getProperty("mod_version").matches("\\d+\\.\\d+\\.\\d+"), props.getProperty("mod_version"));
    }

    @Test
    void javaVersionIs25() {
        assertEquals("25", props.getProperty("java_version"));
    }

    @Test
    void changelogDescribes26_4() throws Exception {
        String changelog = Files.readString(TestSupport.ROOT.resolve("Changelog.md"));
        assertTrue(changelog.contains("26.4"), "Changelog.md does not mention 26.4");
    }
}
