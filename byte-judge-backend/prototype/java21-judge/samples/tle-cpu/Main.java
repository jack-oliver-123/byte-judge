public class Main {
    public static void main(String[] args) {
        long s = 0;
        while (true) {
            s += 1;
            if (s == Long.MIN_VALUE) {
                System.out.println(s);
            }
        }
    }
}
