package dacn;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.jar.JarFile;
import java.util.regex.Pattern;

/** Verifies the runnable artifact, including resources not checked by javac. */
public final class PackagingTest {
    private PackagingTest() { }
    public static void main(String[] args) throws Exception {
        int checks = 0;
        Path jarPath = Path.of("dist", "DACN.jar");
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            var schema = jar.getJarEntry("dacn/data/schema.sql");
            if (schema == null) throw new AssertionError("Runnable JAR is missing dacn/data/schema.sql");
            checks++;
            String sql;
            try (var input = jar.getInputStream(schema)) { sql = new String(input.readAllBytes(), StandardCharsets.UTF_8); }
            if (Pattern.compile("CREATE\\s+TABLE\\s+IF\\s+NOT\\s+EXISTS", Pattern.CASE_INSENSITIVE).matcher(sql).results().count() != 18) {
                throw new AssertionError("Expected the complete 18-table MySQL schema in the JAR");
            }
            checks++;
            var attributes = jar.getManifest().getMainAttributes();
            if (!"dacn.DACN".equals(attributes.getValue("Main-Class"))) throw new AssertionError("Wrong application entry point");
            checks++;
            String classPath = attributes.getValue("Class-Path");
            if (classPath == null || !classPath.contains("mysql-connector-j")) throw new AssertionError("JDBC driver absent from JAR manifest");
            if (!classPath.contains("zxing-core")) throw new AssertionError("VietQR image library absent from JAR manifest");
            for (String dependency : classPath.split("\\s+")) {
                if (!Files.isRegularFile(jarPath.getParent().resolve(dependency))) throw new AssertionError("Missing runtime dependency: " + dependency);
            }
            checks++;
            if (jar.getJarEntry("config/database.properties") != null) throw new AssertionError("Local database credentials must stay outside the JAR");
            if (jar.getJarEntry("config/transfer.properties") != null) throw new AssertionError("Receiving account settings must stay outside the JAR");
            checks++;
        }
        System.out.println("PASS: " + checks + " JAR packaging checks (schema, tables, entry point, JDBC driver, external credentials).");
    }
}
