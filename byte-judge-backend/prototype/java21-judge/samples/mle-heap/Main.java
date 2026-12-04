import java.util.*;

public class Main {
    public static void main(String[] args) {
        List<byte[]> blocks = new ArrayList<>();
        while (true) {
            byte[] chunk = new byte[8 * 1024 * 1024];
            for (int i = 0; i < chunk.length; i += 4096) {
                chunk[i] = 1;
            }
            blocks.add(chunk);
        }
    }
}
