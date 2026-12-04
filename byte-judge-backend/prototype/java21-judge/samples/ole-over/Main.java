import java.io.*;
import java.util.*;

public class Main {
    public static void main(String[] args) throws IOException {
        byte[] buf = new byte[1024 * 1024 + 1];
        Arrays.fill(buf, (byte) 'a');
        System.out.write(buf);
        System.out.flush();
    }
}
