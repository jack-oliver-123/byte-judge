import java.io.*;
import java.util.*;

public class Main {
    public static void main(String[] args) throws Exception {
        byte[] chunk = new byte[65536];
        Arrays.fill(chunk, (byte) 'a');
        for (int i = 0; i < 60; i++) {
            System.out.write(chunk);
            System.out.flush();
            Thread.sleep(100);
        }
    }
}
