public final class PrintPrice {
    private static final int BULK_FROM = 20;
    private static final int MAX_PAGES = 100;
    private static final int REGULAR_TETRI = 10;
    private static final int BULK_TETRI = 8;
    private static final int MAX_CHARGE_TETRI = 300;

    private PrintPrice() {}

    public static int quote(int pages) {
        if (pages < 1 || pages > MAX_PAGES) {
            throw new IllegalArgumentException("Pages must be between 1 and 100");
        }
        int subtotal = pages * ratePerPage(pages);
        return Math.min(subtotal, MAX_CHARGE_TETRI);
    }

    private static int ratePerPage(int pages) {
        return pages >= BULK_FROM ? BULK_TETRI : REGULAR_TETRI;
    }
}
