import java.nio.file.*;

public class Main {
    public static void main(String[] args) throws Exception {
        Path p = Files.createTempFile(Path.of("/tmp"), "bj-", ".tmp");
        Files.writeString(p, "ok");
        System.out.println(Files.readString(p));
    }
}
