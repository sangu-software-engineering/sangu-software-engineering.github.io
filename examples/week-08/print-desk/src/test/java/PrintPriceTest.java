import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PrintPriceTest {
    @ParameterizedTest(name = "{0} pages cost {1} tetri")
    @CsvSource({"1, 10", "19, 190", "20, 160", "21, 168"})
    void chargesOneRateForTheWholeJob(int pages, int expected) {
        assertEquals(expected, PrintPrice.quote(pages));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 101})
    void refusesOrdersOutsideThePageRange(int pages) {
        assertThrows(IllegalArgumentException.class, () -> PrintPrice.quote(pages));
    }

    @ParameterizedTest(name = "with the cap, {0} pages cost {1} tetri")
    @CsvSource({"37, 296", "38, 300", "100, 300"})
    void capsTheTotalAtThreeLari(int pages, int expected) {
        assertEquals(expected, PrintPrice.quote(pages));
    }
}
