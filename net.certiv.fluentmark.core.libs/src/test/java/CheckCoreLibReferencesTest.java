import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CheckCoreLibReferencesTest {

	private static final String MANIFEST = "META-INF/MANIFEST.MF (Bundle-ClassPath)";
	private static final String CLASSPATH = ".classpath";

	@TempDir
	Path coreDir;

	@Test
	void reportsNoProblemsIfLibFolderAndReferencesMatch() throws Exception {
		libJars("flexmark-ext-gfm-tables-0.66.0.jar", "markdown-core-1.1.0-20261215-1309.jar");
		manifest(".", "lib/flexmark-ext-gfm-tables-0.66.0.jar", "lib/markdown-core-1.1.0-20261215-1309.jar");
		classpath("lib/flexmark-ext-gfm-tables-0.66.0.jar", "lib/markdown-core-1.1.0-20261215-1309.jar");
		buildProperties("META-INF/,\\\n               .,\\\n               lib/");

		assertEquals(List.of(), CheckCoreLibReferences.check(coreDir));
	}

	@Test
	void ignoresEntriesOutsideTheLibFolderAndOtherClasspathEntryKinds() throws Exception {
		libJars("txtmark-0.13.jar");
		manifest(".", "other/foo-1.0.jar", "lib/txtmark-0.13.jar;foo=bar");
		Files.writeString(coreDir.resolve(".classpath"), """
				<?xml version="1.0" encoding="UTF-8"?>
				<classpath>
					<classpathentry kind="src" path="src"/>
					<classpathentry kind="con" path="org.eclipse.jdt.launching.JRE_CONTAINER"/>
					<classpathentry kind="lib" path="other/foo-1.0.jar"/>
					<classpathentry kind="lib" path="lib/txtmark-0.13.jar" sourcepath="lib/txtmark-0.13-sources.jar"/>
					<classpathentry kind="output" path="bin"/>
				</classpath>
				""");
		buildProperties("lib/");

		assertEquals(List.of(), CheckCoreLibReferences.check(coreDir));
	}

	@Test
	void reportsVersionMismatchesWithBothVersions() throws Exception {
		libJars("flexmark-0.66.0.jar", "flexmark-ext-gfm-tables-0.66.0.jar", "markdown-core-1.1.0-20261215-1309.jar");
		manifest("lib/flexmark-0.66.0.jar", "lib/flexmark-ext-gfm-tables-0.65.0.jar",
				"lib/markdown-core-1.1.0-20261201-0000.jar");
		classpath("lib/flexmark-0.66.0.jar", "lib/flexmark-ext-gfm-tables-0.66.0.jar",
				"lib/markdown-core-1.1.0-20261215-1309.jar");
		buildProperties("lib/");

		assertEquals(List.of(
				MANIFEST + ": version mismatch for flexmark-ext-gfm-tables: references version 0.65.0, "
						+ "but the lib folder contains version 0.66.0 (lib/flexmark-ext-gfm-tables-0.66.0.jar)",
				MANIFEST + ": version mismatch for markdown-core: references version 1.1.0-20261201-0000, "
						+ "but the lib folder contains version 1.1.0-20261215-1309 "
						+ "(lib/markdown-core-1.1.0-20261215-1309.jar)"),
				CheckCoreLibReferences.check(coreDir));
	}

	@Test
	void reportsVersionMismatchInClasspath() throws Exception {
		libJars("txtmark-0.13.jar");
		manifest("lib/txtmark-0.13.jar");
		classpath("lib/txtmark-0.12.jar");
		buildProperties("lib/");

		assertEquals(List.of(CLASSPATH + ": version mismatch for txtmark: references version 0.12, "
				+ "but the lib folder contains version 0.13 (lib/txtmark-0.13.jar)"),
				CheckCoreLibReferences.check(coreDir));
	}

	@Test
	void reportsMissingAndUnreferencedJars() throws Exception {
		libJars("ST4-4.0.8.jar", "txtmark-0.13.jar");
		manifest("lib/ST4-4.0.8.jar", "lib/foo-1.0.jar");
		classpath("lib/ST4-4.0.8.jar", "lib/txtmark-0.13.jar");
		buildProperties("lib/");

		assertEquals(List.of(
				MANIFEST + ": references lib/foo-1.0.jar, which is not in the lib folder",
				MANIFEST + ": does not reference lib/txtmark-0.13.jar"),
				CheckCoreLibReferences.check(coreDir));
	}

	@Test
	void doesNotPairJarsWithoutVersion() throws Exception {
		libJars("foo.jar");
		manifest("lib/bar.jar");
		classpath("lib/foo.jar");
		buildProperties("lib/");

		assertEquals(List.of(
				MANIFEST + ": references lib/bar.jar, which is not in the lib folder",
				MANIFEST + ": does not reference lib/foo.jar"),
				CheckCoreLibReferences.check(coreDir));
	}

	@Test
	void reportsAllReferencesIfLibFolderIsMissing() throws Exception {
		manifest("lib/txtmark-0.13.jar");
		classpath("lib/txtmark-0.13.jar");
		buildProperties("lib/");

		assertEquals(List.of(
				MANIFEST + ": references lib/txtmark-0.13.jar, which is not in the lib folder",
				CLASSPATH + ": references lib/txtmark-0.13.jar, which is not in the lib folder"),
				CheckCoreLibReferences.check(coreDir));
	}

	@Test
	void reportsBuildPropertiesWithoutLibFolder() throws Exception {
		libJars("txtmark-0.13.jar");
		manifest("lib/txtmark-0.13.jar");
		classpath("lib/txtmark-0.13.jar");
		buildProperties("META-INF/,\\\n               lib/txtmark-0.13.jar");

		assertEquals(List.of("build.properties: bin.includes does not include the lib folder (lib/)"),
				CheckCoreLibReferences.check(coreDir));
	}

	@Test
	void acceptsLibFolderWithoutTrailingSlashInBuildProperties() throws Exception {
		libJars("txtmark-0.13.jar");
		manifest("lib/txtmark-0.13.jar");
		classpath("lib/txtmark-0.13.jar");
		buildProperties("META-INF/,lib");

		assertEquals(List.of(), CheckCoreLibReferences.check(coreDir));
	}

	private void libJars(String... names) throws Exception {
		Path libDir = Files.createDirectories(coreDir.resolve("lib"));
		for (String name : names) {
			Files.createFile(libDir.resolve(name));
		}
	}

	private void manifest(String... bundleClassPathEntries) throws Exception {
		Path manifestFile = Files.createDirectories(coreDir.resolve("META-INF")).resolve("MANIFEST.MF");
		// Manifest lines are limited to 72 bytes, so continue each further entry on its own line.
		String bundleClassPath = String.join(",\n ", bundleClassPathEntries);
		Files.writeString(manifestFile, "Manifest-Version: 1.0\nBundle-SymbolicName: test\nBundle-ClassPath: "
				+ bundleClassPath + "\n");
	}

	private void classpath(String... libPaths) throws Exception {
		String entries = List.of(libPaths).stream()
				.map(path -> "\t<classpathentry kind=\"lib\" path=\"" + path + "\"/>\n")
				.collect(Collectors.joining());
		Files.writeString(coreDir.resolve(".classpath"),
				"<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<classpath>\n" + entries + "</classpath>\n");
	}

	private void buildProperties(String binIncludes) throws Exception {
		Files.writeString(coreDir.resolve("build.properties"), "bin.includes = " + binIncludes + "\n");
	}
}
