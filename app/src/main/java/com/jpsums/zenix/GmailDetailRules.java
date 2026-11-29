package com.jpsums.zenix;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class GmailDetailRules {
    private static final String MONTH = "(?:Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:tember)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)";
    private static final Pattern DATES = Pattern.compile("(?i)(?<![\\p{L}\\p{N}])(?:\\d{4}-\\d{2}-\\d{2}|\\d{1,2} " + MONTH + " \\d{4}|" + MONTH + " \\d{1,2},? \\d{4})(?![\\p{L}\\p{N}])");
    private static final Pattern DUE = Pattern.compile("(?i)\\b(?:due|payment deadline|pay by|balance payable)\\b");
    private static final Pattern REFUND = Pattern.compile("(?i)\\b(?:refund(?:ed|s)?|reimburs(?:e|ed|ement))\\b");
    private static final String CURRENCY = "(?:AED|USD|GBP|EUR|CAD|AUD|SAR|QAR|OMR|KWD|BHD|INR|PHP)";
    private static final String NUM = "[+-]?(?:\\d{1,3}(?:,\\d{3})+|\\d{1,9})(?:\\.\\d{1,3})?";
    private static final Pattern AMOUNT = Pattern.compile("(?i)(?<![\\p{L}\\p{N}.,])(?:" + CURRENCY + " ?" + NUM + "|" + NUM + " ?" + CURRENCY + ")(?![\\p{L}\\p{N}]|[.,]\\d)");
    private static final Pattern SPLIT = Pattern.compile("(?<=[!?;])\\s+|(?<=\\.)\\s+(?=[A-Z])");
    private static final List<DateTimeFormatter> FORMATS = buildFormats();

    private GmailDetailRules() {}

    private static List<DateTimeFormatter> buildFormats() {
        List<DateTimeFormatter> formats = new ArrayList<>();
        formats.add(DateTimeFormatter.ISO_LOCAL_DATE);
        for (String p : new String[]{"d MMM uuuu","d MMMM uuuu","MMM d uuuu","MMMM d uuuu"}) {
            formats.add(new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(p)
                    .toFormatter(Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT));
        }
        return formats;
    }

    static final class Candidate {
        final String kind;
        final String quote;
        final List<LocalDate> dates;
        final List<String> amounts;
        Candidate(String kind, String quote, List<LocalDate> dates, List<String> amounts) {
            this.kind=kind; this.quote=quote; this.dates=dates; this.amounts=amounts;
        }
    }

    static String clean(String raw) {
        if (raw == null) return "";
        return raw.substring(0, Math.min(raw.length(), 1200)).replaceAll("[\\p{Cc}\\p{Cf}]", " ").replaceAll("\\s+", " ").trim();
    }

    static List<Candidate> candidates(String snippet) {
        List<Candidate> results = new ArrayList<>();
        for (String clause : SPLIT.split(clean(snippet))) {
            boolean due = DUE.matcher(clause).find(), refund = REFUND.matcher(clause).find();
            if (!due && !refund) continue;
            LinkedHashSet<LocalDate> dates = new LinkedHashSet<>();
            Matcher date = DATES.matcher(clause);
            while (date.find() && dates.size() < 5) {
                for (DateTimeFormatter fmt : FORMATS) try {
                    LocalDate value = LocalDate.parse(date.group().replace(",", ""), fmt);
                    if (value.getYear() >= 1970 && value.getYear() <= 2100) dates.add(value);
                    break;
                } catch (RuntimeException invalid) { }
            }
            LinkedHashSet<String> amounts = new LinkedHashSet<>();
            Matcher money = AMOUNT.matcher(clause);
            while (money.find() && amounts.size() < 5) amounts.add(money.group());
            if (amounts.isEmpty() && dates.isEmpty()) continue;
            results.add(new Candidate(due && refund ? "Due-date / refund wording" : due ? "Payment / due-date wording" : "Refund wording",
                    clause, new ArrayList<>(dates), new ArrayList<>(amounts)));
            if (results.size() == 4) break;
        }
        return results;
    }
}
