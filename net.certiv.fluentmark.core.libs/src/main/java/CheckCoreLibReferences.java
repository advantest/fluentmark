import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.Manifest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Checks that the jars in the core plug-in's lib folder match the jars referenced in its
 * META-INF/MANIFEST.MF (Bundle-ClassPath) and .classpath, and that build.properties includes the lib folder.
 * Reports missing and unreferenced jars as well as version mismatches.
 * <p>
 * Usage: {@code java CheckCoreLibReferences.java <core plug-in directory>}
 */
public class CheckCoreLibReferences {

	private static final String LIB_PREFIX = "lib/";
	private static final Pattern JAR_NAME_PATTERN = Pattern.compile("(.+?)-(\\d[^/]*)\\.jar");

	public static void main(String[] args) throws Exception {
		if (args.length != 1) {
			System.err.println("Usage: java CheckCoreLibReferences.java <core plug-in directory>");
			System.exit(2);
		}
		Path coreDir = Path.of(args[0]).toRealPath();

		List<String> problems = check(coreDir);
		if (!problems.isEmpty()) {
			System.err.println("The jars in " + coreDir.resolve("lib") + " do not match the references in the core plug-in:");
			problems.forEach(problem -> System.err.println("  - " + problem));
			System.err.println("Update the references, e.g. after changing library versions in the pom.xml of "
					+ "net.certiv.fluentmark.core.libs.");
			System.exit(1);
		}
		System.out.println("All " + readLibJars(coreDir.resolve("lib")).size()
				+ " jars in the core plug-in's lib folder are referenced correctly.");
	}

	/**
	 * Checks the given core plug-in directory.
	 *
	 * @return the problems found, or an empty list if the lib folder and the references match
	 */
	static List<String> check(Path coreDir) throws Exception {
		Set<String> libJars = readLibJars(coreDir.resolve("lib"));
		List<String> problems = new ArrayList<>();
		check("META-INF/MANIFEST.MF (Bundle-ClassPath)", libJars,
				readBundleClassPathJars(coreDir.resolve("META-INF/MANIFEST.MF")), problems);
		check(".classpath", libJars, readClasspathJars(coreDir.resolve(".classpath")), problems);
		checkBuildProperties(coreDir.resolve("build.properties"), problems);
		return problems;
	}

	private static Set<String> readLibJars(Path libDir) throws IOException {
		if (!Files.isDirectory(libDir)) {
			return new TreeSet<>();
		}
		try (Stream<Path> files = Files.list(libDir)) {
			return files.map(file -> file.getFileName().toString())
					.filter(name -> name.endsWith(".jar"))
					.collect(Collectors.toCollection(TreeSet::new));
		}
	}

	private static Set<String> readBundleClassPathJars(Path manifestFile) throws IOException {
		try (InputStream in = Files.newInputStream(manifestFile)) {
			String bundleClassPath = new Manifest(in).getMainAttributes().getValue("Bundle-ClassPath");
			if (bundleClassPath == null) {
				return new TreeSet<>();
			}
			return Arrays.stream(bundleClassPath.split(","))
					.map(entry -> entry.split(";")[0].trim())
					.filter(entry -> entry.startsWith(LIB_PREFIX))
					.map(entry -> entry.substring(LIB_PREFIX.length()))
					.collect(Collectors.toCollection(TreeSet::new));
		}
	}

	private static Set<String> readClasspathJars(Path classpathFile) throws Exception {
		NodeList entries = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(classpathFile.toFile())
				.getElementsByTagName("classpathentry");
		Set<String> jars = new TreeSet<>();
		for (int i = 0; i < entries.getLength(); i++) {
			Element entry = (Element) entries.item(i);
			String path = entry.getAttribute("path");
			if ("lib".equals(entry.getAttribute("kind")) && path.startsWith(LIB_PREFIX)) {
				jars.add(path.substring(LIB_PREFIX.length()));
			}
		}
		return jars;
	}

	private static void checkBuildProperties(Path buildPropertiesFile, List<String> problems) throws IOException {
		Properties properties = new Properties();
		try (InputStream in = Files.newInputStream(buildPropertiesFile)) {
			properties.load(in);
		}
		boolean includesLib = Arrays.stream(properties.getProperty("bin.includes", "").split(","))
				.map(String::trim)
				.anyMatch(entry -> entry.equals("lib/") || entry.equals("lib"));
		if (!includesLib) {
			problems.add("build.properties: bin.includes does not include the lib folder (lib/)");
		}
	}

	private static void check(String fileDescription, Set<String> libJars, Set<String> referencedJars,
			List<String> problems) {
		Set<String> unreferenced = new TreeSet<>(libJars);
		unreferenced.removeAll(referencedJars);
		Set<String> missing = new TreeSet<>(referencedJars);
		missing.removeAll(libJars);

		Map<String, String> unreferencedByArtifact = byArtifact(unreferenced);
		for (String referencedJar : missing) {
			String artifact = artifact(referencedJar);
			String actualJar = unreferencedByArtifact.get(artifact);
			if (actualJar != null) {
				problems.add(fileDescription + ": version mismatch for " + artifact + ": references version "
						+ version(referencedJar) + ", but the lib folder contains version " + version(actualJar)
						+ " (" + LIB_PREFIX + actualJar + ")");
				unreferenced.remove(actualJar);
			} else {
				problems.add(fileDescription + ": references " + LIB_PREFIX + referencedJar
						+ ", which is not in the lib folder");
			}
		}
		for (String jar : unreferenced) {
			problems.add(fileDescription + ": does not reference " + LIB_PREFIX + jar);
		}
	}

	private static Map<String, String> byArtifact(Set<String> jars) {
		Map<String, String> result = new TreeMap<>();
		for (String jar : jars) {
			result.put(artifact(jar), jar);
		}
		return result;
	}

	private static String artifact(String jar) {
		Matcher matcher = JAR_NAME_PATTERN.matcher(jar);
		return matcher.matches() ? matcher.group(1) : jar;
	}

	private static String version(String jar) {
		Matcher matcher = JAR_NAME_PATTERN.matcher(jar);
		return matcher.matches() ? matcher.group(2) : "?";
	}
}
