import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Verify the generated Phigros 4.1.0 (161) save template against all required key families. */
public class CheckTemplate {
    static byte[] derive(String s) {
        byte[] raw = s.getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[raw.length];
        for (int i = 0; i < raw.length; i++) {
            int v = raw[i] & 255;
            out[i] = (byte) ((raw[(i + 1) % raw.length] & 255) ^ (Integer.reverse(v) >>> 24));
        }
        return out;
    }

    public static void main(String[] args) throws Exception {
        Cipher dec = Cipher.getInstance("AES/CBC/PKCS5Padding");
        dec.init(Cipher.DECRYPT_MODE,
                new SecretKeySpec(derive("Phigros.enc.j57vnvr8wlZssXM7eWpa"), "AES"),
                new IvParameterSpec(derive("Q4zHm5vUEMJJ3iS9")));

        String xml = new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("<string\\b[^>]*\\bname=\"([^\"]+)\"[^>]*>(.*?)</string>", Pattern.DOTALL)
                .matcher(xml);
        Map<String, String> map = new HashMap<String, String>();
        int k0 = 0, k1 = 0, k2 = 0, k3 = 0, colOpened = 0, unlocked = 0, apRecords = 0, bogusAvatar = 0;
        while (m.find()) {
            String k = new String(dec.doFinal(Base64.getDecoder().decode(URLDecoder.decode(m.group(1), "UTF-8"))),
                    StandardCharsets.UTF_8);
            String v = new String(dec.doFinal(Base64.getDecoder().decode(URLDecoder.decode(m.group(2), "UTF-8"))),
                    StandardCharsets.UTF_8);
            map.put(k, v);
            if (k.contains(".Record.")) {
                if ("{\"s\":1000000,\"a\":100.0,\"c\":1}".equals(v)) apRecords++;
            } else if (k.startsWith("0key")) k0++;
            else if (k.startsWith("1key")) k1++;
            else if (k.startsWith("2key")) k2++;
            else if (k.startsWith("3key")) k3++;
            else if (k.endsWith("CollectionTextOpened")) colOpened++;
            else if (k.endsWith("Unlocked")) unlocked++;
            else if (k.startsWith("avatar.")) bogusAvatar++;
        }

        // Verify every chart in chart-catalog.tsv is present as AP
        int missingCharts = 0;
        int totalCatalog = 0;
        for (String line : Files.readAllLines(Paths.get(args[1]), StandardCharsets.UTF_8)) {
            if (line.isEmpty()) continue;
            String key = line.split("\t", -1)[0];
            if (key.isEmpty()) continue;
            totalCatalog++;
            if (!"{\"s\":1000000,\"a\":100.0,\"c\":1}".equals(map.get(key))) {
                missingCharts++;
                System.err.println("Missing/non-AP chart: " + key);
            }
        }

        String[] mustExist = {
            "STARGAZERS.proxime.0.Record.EZ",
            "STARGAZERS.proxime.0.Record.AT",
            "OMG.DopamnevszEnsEn.0.Record.IN",
            "Introduction.Record.EZ",
            "1keyshijian0",
            "1keyzhanshi2",
            "2keySTARGAZERS",
            "2keyOMG",
            "3keyIntroduction",
            "3keyAlkaid",
            "SpasmodicCollectionTextOpened",
            "C8DistortedFateUnlocked",
            "C9S6Unlocked",
        };
        int missingMust = 0;
        for (String key : mustExist) {
            if (!map.containsKey(key)) {
                System.err.println("Missing required key: " + key);
                missingMust++;
            }
        }

        System.out.println("CHECK total=" + map.size() + " catalog=" + totalCatalog + " apRecords=" + apRecords
                + " 0key=" + k0 + " 1key=" + k1 + " 2key=" + k2 + " 3key=" + k3
                + " colOpened=" + colOpened + " unlocked=" + unlocked + " bogusAvatar=" + bogusAvatar);
        if (missingCharts > 0 || missingMust > 0 || k1 != 320 || k3 != 109 || colOpened != 320 || bogusAvatar != 0 || apRecords != totalCatalog) {
            throw new AssertionError("Template verification failed!");
        }
        System.out.println("TEMPLATE VERIFICATION PASSED");
    }
}
