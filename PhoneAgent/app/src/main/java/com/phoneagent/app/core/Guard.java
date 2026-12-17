package com.phoneagent.app.core;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/* loaded from: /tmp/claude-0/s/067287888229/scratchpad/apk/classes.dex */
public final class Guard {
    public static final int DESTRUCTIVE = 1;
    public static final int MONEY = 2;
    public static final int NONE = 0;
    /* All entries are in normalize()d form: lowercase, no tashkeel, ة->ه, ى->ي, أ/إ/آ/ٱ->ا. */
    private static final Set<String> MONEY_WORDS = new HashSet(Arrays.asList("pay", "buy", "purchase", "purchases", "purchasing", "checkout", "subscribe", "transfer", "withdraw", "donate", "payment", "payments", "paynow", "recharge", "topup", "ادفع", "دفع", "اشتر", "اشتري", "اشتره", "اشتريه", "شراء", "اشترك", "اشتراك", "تحويل", "سحب", "تبرع", "اطلب", "سداد", "سدد", "اشحن"));
    private static final String[] MONEY_PHRASES = {"send money", "place order", "order now", "confirm order", "complete order", "submit order", "top up", "pay now", "اتمام الطلب", "تاكيد الطلب", "ارسال الاموال", "اتمام الشراء", "شحن الرصيد", "اعاده الشحن", "حول المبلغ", "حول مبلغ", "حول الي", "حول رصيد", "حول الرصيد"};
    private static final Set<String> DESTRUCTIVE_WORDS = new HashSet(Arrays.asList("delete", "deleting", "remove", "uninstall", "erase", "reset", "format", "wipe", "حذف", "احذف", "ازاله", "ازل", "مسح", "امسح", "فرمته", "تهيئه"));
    private static final String[] DESTRUCTIVE_PHRASES = {"clear data", "factory reset", "move to trash", "move to bin", "الغاء التثبيت", "اعاده ضبط", "اعاده تعيين", "مسح البيانات", "نقل الي سله المهملات"};
    private static final String[] PREFIXES = {"وال", "بال", "فال", "لل", "ال", "و", "ل", "ب", "ف"};
    private static final String[] SUFFIXES = {"ها", "ه"};
    /* Child segments of a merged label longer than this many words are treated as content (chat previews), not button text. */
    private static final int MAX_CHILD_WORDS = 5;
    private static final int MAX_SEGMENT = 48;

    private Guard() {
    }

    public static String normalize(String str) {
        if (str == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(str.length());
        String lowerCase = str.toLowerCase(Locale.ROOT);
        for (int i = 0; i < lowerCase.length(); i++) {
            char charAt = lowerCase.charAt(i);
            if ((charAt < 1611 || charAt > 1618) && charAt != 1600) {
                if (charAt == 1571 || charAt == 1573 || charAt == 1570 || charAt == 1649) {
                    charAt = 1575;
                } else if (charAt == 1577) {
                    charAt = 1607;
                } else if (charAt == 1609) {
                    charAt = 1610;
                }
                if (!Character.isLetterOrDigit(charAt)) {
                    charAt = ' ';
                }
                sb.append(charAt);
            }
        }
        return sb.toString().replaceAll("\\s+", " ").trim();
    }

    /* Exact token, or token with a trailing attached pronoun (ها / ه) whose stem is in the set. */
    private static boolean inSet(String tok, Set<String> set) {
        if (set.contains(tok)) {
            return true;
        }
        for (String suf : SUFFIXES) {
            if (tok.endsWith(suf) && tok.length() - suf.length() >= 3 && set.contains(tok.substring(0, tok.length() - suf.length()))) {
                return true;
            }
        }
        return false;
    }

    /* Token equals the word, or equals it after removing one leading Arabic particle/article. */
    private static boolean tokenIs(String tok, String word) {
        if (tok.equals(word)) {
            return true;
        }
        for (String pre : PREFIXES) {
            if (tok.length() == pre.length() + word.length() && tok.startsWith(pre) && tok.endsWith(word)) {
                return true;
            }
        }
        return false;
    }

    /* Last word of a multi-word phrase may carry a plural / nisba ending (تاكيد الطلبيه, اتمام الطلبات). */
    private static final String[] PHRASE_END_SUFFIXES = {"يه", "ات"};

    private static boolean lastWordIs(String tok, String word) {
        if (tok.equals(word)) {
            return true;
        }
        for (String suf : PHRASE_END_SUFFIXES) {
            if (tok.length() == word.length() + suf.length() && tok.startsWith(word) && tok.endsWith(suf)) {
                return true;
            }
        }
        return false;
    }

    /* Word-bounded phrase match; the phrase's first word may carry a leading particle (e.g. لاتمام الطلب). */
    private static boolean hasPhrase(String[] toks, String phrase) {
        String[] p = phrase.split(" ");
        for (int i = 0; i + p.length <= toks.length; i++) {
            if (!tokenIs(toks[i], p[0])) {
                continue;
            }
            boolean ok = true;
            for (int j = 1; j < p.length; j++) {
                if (!(j == p.length - 1 ? lastWordIs(toks[i + j], p[j]) : toks[i + j].equals(p[j]))) {
                    ok = false;
                    break;
                }
            }
            if (ok) {
                return true;
            }
        }
        return false;
    }

    private static boolean hit(String str, Set<String> set, String[] strArr) {
        if (str.length() == 0) {
            return false;
        }
        String[] toks = str.split(" ");
        for (String phrase : strArr) {
            if (hasPhrase(toks, phrase)) {
                return true;
            }
        }
        for (String tok : toks) {
            if (inSet(tok, set)) {
                return true;
            }
            for (String pre : PREFIXES) {
                if (tok.length() > pre.length() + 1 && tok.startsWith(pre) && inSet(tok.substring(pre.length()), set)) {
                    return true;
                }
            }
        }
        return false;
    }

    /* Number of tokens that contain a letter: amounts like "1,249.00" / "١٬٢٤٩٫٠٠" split into digit-only tokens and must not count as words. */
    private static int words(String n) {
        int c = 0;
        for (String t : n.split(" ")) {
            for (int i = 0; i < t.length(); i++) {
                if (Character.isLetter(t.charAt(i))) {
                    c++;
                    break;
                }
            }
        }
        return c;
    }

    private static int classifyOne(String str) {
        String n = normalize(str);
        if (hit(n, MONEY_WORDS, MONEY_PHRASES)) {
            return MONEY;
        }
        return hit(n, DESTRUCTIVE_WORDS, DESTRUCTIVE_PHRASES) ? DESTRUCTIVE : NONE;
    }

    /*
     * Labels may be merged by TreeWalker as "own | child1 | child2 ..." (and truncated with "…").
     * Each segment is classified on its own; the first segment keeps the old rule (<= 48 chars),
     * later (child) segments must also be short button-like texts (<= 5 words) so chat-list rows
     * with message previews do not raise false alarms.
     */
    public static int classify(String str) {
        if (str == null || str.length() == 0) {
            return NONE;
        }
        String[] parts = str.split(" \\| ");
        int best = NONE;
        for (int k = 0; k < parts.length; k++) {
            String part = parts[k].trim();
            if (part.endsWith("…")) {
                part = part.substring(0, part.length() - 1).trim();
            }
            if (part.length() == 0 || part.length() > MAX_SEGMENT) {
                continue;
            }
            if (k > 0) {
                if (words(normalize(part)) > MAX_CHILD_WORDS) {
                    continue;
                }
            }
            int c = classifyOne(part);
            if (c > best) {
                best = c;
            }
            if (best == MONEY) {
                break;
            }
        }
        return best;
    }
}
