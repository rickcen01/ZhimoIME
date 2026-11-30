package dev.zhimo.ime;

import android.content.Context;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.GZIPInputStream;

/** Loaded only while importing a public word list. Longer dictionary readings resolve polyphones. */
final class HotReadings {
    private final Map<String,String> pronunciations = new HashMap<>();
    HotReadings(Context context) throws IOException {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(new GZIPInputStream(
                context.getAssets().open("hotword-readings.tsv.gz")), StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null;) {
                int split = line.indexOf('\t');
                pronunciations.put(line.substring(0, split), line.substring(split + 1));
            }
        }
    }
    String code(String title) {
        List<String> pieces = new ArrayList<>();
        String[] numbers = {"ling","yi","er","san","si","wu","liu","qi","ba","jiu"};
        for (int i = 0; i < title.length();) {
            int cp = title.codePointAt(i);
            if (Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN) {
                int end = Math.min(i + 8, title.length());
                String reading = null;
                while (end > i && (reading = pronunciations.get(title.substring(i, end))) == null) end--;
                if (reading == null) return "";
                pieces.add(reading); i = end;
            } else if ((cp >= 'a' && cp <= 'z') || (cp >= 'A' && cp <= 'Z')) {
                int start = i++;
                while (i < title.length() && ((title.charAt(i) | 32) >= 'a' && (title.charAt(i) | 32) <= 'z')) i++;
                pieces.add(title.substring(start, i).toLowerCase(Locale.ROOT));
            } else {
                if (cp >= '0' && cp <= '9') pieces.add(numbers[cp - '0']);
                i += Character.charCount(cp);
            }
        }
        return String.join("'", pieces);
    }
}
