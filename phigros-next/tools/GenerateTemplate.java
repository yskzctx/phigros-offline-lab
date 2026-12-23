import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Rebuild the encrypted Phigros 4.1.0 (161) all-AP save template from the audited 4.0.1 base.
 *
 * Verified PlayerPrefs key families in Phigros 4.1.0 libil2cpp.so:
 *   - 0key<Name>  : Single-collection song unlocks (148)
 *   - 1key<Id>    : Collection item unlocks (320, paired with <Id>CollectionTextOpened)
 *   - 2key<Name>  : Illustration unlocks (333 + new 4.1.0 songs)
 *   - 3key<Name>  : Avatar unlocks (109, AvatarInfo.get_KeyType() == 3)
 *   - C8*Unlocked / C9*Unlocked : Chapter 8 & 9 story unlock flags (18)
 *   - <Song>.<Composer>.0.Record.<Diff> : Chart records (1072 in 4.1.0)
 */
public class GenerateTemplate {
    private static final String[] NEW_410_ILLUSTRATIONS = {
        "STARGAZERS",
        "OMG",
        "Introduction",
        // 4.2.0 (163) Rizline chapter songs — display-name (songsKey) rule, same
        // pattern as the 4.1.0 additions. Their illustrations may be auto-unlocked
        // with the chapter; setting them is harmless and keeps the template complete.
        "Written Lines",
        "Pierrot Fixer",
        "Never Say Goodbye",
    };

    static byte[] derive(String s) {
        byte[] raw = s.getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[raw.length];
        for (int i = 0; i < raw.length; i++) {
            int v = raw[i] & 255;
            out[i] = (byte) ((raw[(i + 1) % raw.length] & 255) ^ (Integer.reverse(v) >>> 24));
        }
        return out;
    }

    static Cipher cipher(int mode) throws Exception {
        Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
        c.init(mode, new SecretKeySpec(derive("Phigros.enc.j57vnvr8wlZssXM7eWpa"), "AES"),
                new IvParameterSpec(derive("Q4zHm5vUEMJJ3iS9")));
        return c;
    }

    static String decrypt(Cipher c, String value) throws Exception {
        return new String(c.doFinal(Base64.getDecoder().decode(URLDecoder.decode(value, "UTF-8"))),
                StandardCharsets.UTF_8);
    }

    static String encrypt(Cipher c, String value) throws Exception {
        return URLEncoder.encode(Base64.getEncoder().encodeToString(
                c.doFinal(value.getBytes(StandardCharsets.UTF_8))), "UTF-8");
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            throw new IllegalArgumentException("Usage: GenerateTemplate <all-ap-157.xml> <chart-catalog.tsv> <out.xml>");
        }
        Cipher dec = cipher(Cipher.DECRYPT_MODE);
        Cipher enc = cipher(Cipher.ENCRYPT_MODE);

        String oldXml = new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.UTF_8);
        Map<String, String> keep = new LinkedHashMap<String, String>();
        Matcher entries = Pattern.compile("<string\\b[^>]*\\bname=\"([^\"]+)\"[^>]*>(.*?)</string>", Pattern.DOTALL)
                .matcher(oldXml);
        int oldRecords = 0;
        while (entries.find()) {
            String name;
            String value;
            try {
                name = decrypt(dec, entries.group(1));
                value = decrypt(dec, entries.group(2));
            } catch (Exception ignored) {
                continue;
            }
            if (name.contains(".Record.")) {
                oldRecords++;
                continue;
            }
            // Preserve all genuine 0key (single), 1key (collections), 2key (illustrations),
            // 3key (avatars), CollectionTextOpened, C8/C9*Unlocked, and base flags.
            keep.put(name, value);
        }

        // Write all 4.1.0 catalog chart records as full AP.
        int charts = 0;
        Set<String> songs = new LinkedHashSet<String>();
        for (String line : Files.readAllLines(Paths.get(args[1]), StandardCharsets.UTF_8)) {
            if (line.isEmpty()) continue;
            String key = line.split("\t", -1)[0];
            if (key.isEmpty()) continue;
            charts++;
            keep.put(key, "{\"s\":1000000,\"a\":100.0,\"c\":1}");
            String song = key.split("\\.")[0];
            if (!song.isEmpty()) songs.add(song);
        }

        // Add illustrations for 4.1.0 songs not present in the 4.0.1 dump.
        int addedIllus = 0;
        for (String name : NEW_410_ILLUSTRATIONS) {
            String key = "2key" + name;
            if (!keep.containsKey(key)) {
                keep.put(key, "1");
                addedIllus++;
            }
        }

        int k0 = 0, k1 = 0, k2 = 0, k3 = 0, colOpened = 0, unlockedFlags = 0, records = 0;
        StringBuilder xml = new StringBuilder(keep.size() * 140);
        xml.append("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n");
        for (Map.Entry<String, String> entry : keep.entrySet()) {
            String k = entry.getKey();
            if (k.contains(".Record.")) records++;
            else if (k.startsWith("0key")) k0++;
            else if (k.startsWith("1key")) k1++;
            else if (k.startsWith("2key")) k2++;
            else if (k.startsWith("3key")) k3++;
            else if (k.endsWith("CollectionTextOpened")) colOpened++;
            else if (k.endsWith("Unlocked")) unlockedFlags++;
            xml.append("    <string name=\"").append(encrypt(enc, k)).append("\">")
                    .append(encrypt(enc, entry.getValue())).append("</string>\n");
        }
        xml.append("</map>\n");

        byte[] outBytes = xml.toString().getBytes(StandardCharsets.UTF_8);
        for (int i = 2; i < args.length; i++) {
            Files.write(Paths.get(args[i]), outBytes);
        }
        System.out.println("oldRecords=" + oldRecords + " charts=" + charts + " records=" + records
                + " songs=" + songs.size() + " 0key=" + k0 + " 1key(collections)=" + k1
                + " 2key(illustrations)=" + k2 + " (+new " + addedIllus + ") 3key(avatars)=" + k3
                + " colOpened=" + colOpened + " chapterUnlocked=" + unlockedFlags
                + " totalEntries=" + keep.size());
    }
}
