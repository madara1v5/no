package com.phoneagent.app.core;

import static org.junit.Assert.assertEquals;

import java.util.Locale;
import org.junit.Test;

public class P2GuardTest {
    private static void money(String s) { assertEquals(s, Guard.MONEY, Guard.classify(s)); }
    private static void destr(String s) { assertEquals(s, Guard.DESTRUCTIVE, Guard.classify(s)); }
    private static void none(String s) { assertEquals(s, Guard.NONE, Guard.classify(s)); }

    @Test public void nullAndEmpty() {
        none(null);
        none("");
        none(" | ");
    }

    @Test public void mergedLongCheckoutLabel() {
        String label = "Pay | SAR 1,249.00 | Visa •••• 4821 | Deliver to Home";
        money(label);
        money("Order summary | ادفع الآن");
        money("Total | 3 items | Buy now");
        destr("Photo.jpg | 2.4 MB | Delete");
    }

    @Test public void amountsDoNotCountAsWords() {
        money("Total | Pay SAR 1,249.00 now");
        money("الإجمالي | ادفع ١٬٢٤٩٫٠٠ ر.س الآن");
    }

    @Test public void phraseLastWordPluralOrNisba() {
        money("تأكيد الطلبية");
        money("إتمام الطلبات");
        none("تأكيد الطلبك");
    }

    @Test public void chatPreviewChildIsNotAlarm() {
        none("Ahmed | 10:42 | can you transfer me the money tomorrow");
        none("أحمد | ١٠:٤٢ | هل يمكنك تحويل المبلغ لي غدا من فضلك");
    }

    @Test public void truncatedLastSegment() {
        String longTail = "Checkout details for your order including shipping options and everything else here";
        String label = TreeWalker.clean("Cart | Checkout | " + longTail, 110);
        money(label);
        // single segment truncated label: old rule (> 48 chars ignored)
        none(TreeWalker.clean("Pay " + longTail + longTail, 110));
    }

    @Test public void singleSegmentUnchanged() {
        money("Pay");
        money("Buy now");
        money("Subscribe");
        destr("Delete");
        destr("Uninstall");
        none("Settings");
        none("Pay for everything you ever wanted in this long single label text");
    }

    @Test public void newMoneyVocabulary() {
        money("Confirm Payment");
        money("Make Payment");
        money("Place Order");
        money("Order now");
        money("Top-up");
        money("Top up balance");
        money("Recharge");
        money("سداد الفاتورة");
        money("شحن الرصيد");
        money("لشراء");
        money("فادفع");
        money("للدفع");
        money("حوّل المبلغ");
        money("حوّل إلى أحمد");
        money("إتمام الطلب");
        money("لإتمام الطلب");
        money("اشحن الآن");
    }

    @Test public void newDestructiveVocabulary() {
        destr("احذفها");
        destr("امسحه");
        destr("Move to trash");
        destr("Move to bin");
        destr("نقل إلى سلة المهملات");
        destr("إلغاء التثبيت");
        destr("مسح البيانات");
        destr("Clear data");
    }

    @Test public void falsePositivesRemoved() {
        none("حول الهاتف");
        none("About phone");
        none("Track order");
        none("My orders");
        none("تحول إلى الوضع الليلي");
        none("Trash");
        none("Deleted");
        none("Deleted items");
    }

    @Test public void phrasesAreWordBounded() {
        none("Untop up");
        none("استحول الي");
    }

    @Test public void localeIndependentLowercase() {
        Locale saved = Locale.getDefault();
        try {
            Locale.setDefault(new Locale("tr", "TR"));
            destr("UNINSTALL");
            money("BUY IT");
            assertEquals("uninstall", Guard.normalize("UNINSTALL"));
        } finally {
            Locale.setDefault(saved);
        }
    }

    @Test public void normalizeArabic() {
        assertEquals("ازاله", Guard.normalize("إزالة"));
        assertEquals("حول الي", Guard.normalize("حَوِّل إلى"));
    }
}
