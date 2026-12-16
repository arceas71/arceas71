import in.arceas.titaniumnoir.Symbol;

public class SymbolTest {
    public static void main(String[] x) {
        int s = 100;
        int[] logo = new int[s * s], flat = new int[s * s];
        for (int i = 0; i < s * s; i++) {
            int col = i % s, row = i / s;
            boolean mid = col > 30 && col < 70 && row > 30 && row < 70;
            logo[i] = mid ? 0xFFFFFFFF : 0xFF2266EE;
            flat[i] = 0xFF2266EE;
        }
        int[] m = Symbol.fromArt(logo, s);
        check(m != null && (m[50 * s + 50] >>> 24) == 255 && (m[5 * s + 5] >>> 24) == 0, "symbol split from background");
        check(Symbol.fromArt(flat, s) == null, "plain tile has no symbol");
        check(Symbol.coverage(flat) == 1f, "coverage");
        int[] full = Symbol.relief(logo, logo);
        check(Symbol.solid(logo, s) && !Symbol.solid(m, s) == false, "squares count as solid");
        check(full[50 * s + 50] != full[5 * s + 5], "relief keeps detail");
        System.out.println("all passed");
    }
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
}
