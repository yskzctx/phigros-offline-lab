package com.phigros.next;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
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
 * Phigros local PlayerPrefs XML codec and atomic file helpers.
 * Compatible with the game's existing AES/CBC/PKCS5Padding + URL-Base64 format.
 */
public final class SaveCrypto {
    private static final int MAX_SAVE_BYTES = 8 * 1024 * 1024;
    private static final Pattern ENTRY = Pattern.compile(
            "<string\\b[^>]*\\bname=\"([^\"]+)\"[^>]*>(.*?)</string>", Pattern.DOTALL);
    private static final SecretKeySpec KEY_SPEC = new SecretKeySpec(
            derive("Phigros.enc.j57vnvr8wlZssXM7eWpa"), "AES");
    private static final IvParameterSpec IV_SPEC = new IvParameterSpec(
            derive("Q4zHm5vUEMJJ3iS9"));

    private SaveCrypto() {}

    static byte[] derive(String text) {
        byte[] raw = text.getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[raw.length];
        for (int i = 0; i < raw.length; i++) {
            int value = raw[i] & 255;
            out[i] = (byte) ((raw[(i + 1) % raw.length] & 255) ^ (Integer.reverse(value) >>> 24));
        }
        return out;
    }

    public static Cipher newCipher(int mode) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(mode, KEY_SPEC, IV_SPEC);
        return cipher;
    }

    public static String encrypt(Cipher cipher, String plain) throws Exception {
        byte[] enc = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        return URLEncoder.encode(Base64.getEncoder().encodeToString(enc), "UTF-8");
    }

    public static String decrypt(Cipher cipher, String encoded) throws Exception {
        byte[] raw = Base64.getDecoder().decode(URLDecoder.decode(encoded, "UTF-8"));
        return new String(cipher.doFinal(raw), StandardCharsets.UTF_8);
    }

    public static String encrypt(String plain) throws Exception {
        return encrypt(newCipher(Cipher.ENCRYPT_MODE), plain);
    }

    public static String decrypt(String encoded) throws Exception {
        return decrypt(newCipher(Cipher.DECRYPT_MODE), encoded);
    }

    /** Parse all encrypted <string> entries as raw (encryptedKey -> encryptedValue). */
    public static Map<String, String> parseRawEntries(String xml) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        Matcher m = ENTRY.matcher(xml);
        while (m.find()) {
            out.put(m.group(1), m.group(2));
        }
        return out;
    }

    /** Decrypt all valid encrypted <string> entries into (plainKey -> plainValue). */
    public static Map<String, String> decryptXmlEntries(String xml) throws Exception {
        Cipher dec = newCipher(Cipher.DECRYPT_MODE);
        Map<String, String> out = new LinkedHashMap<String, String>();
        Matcher m = ENTRY.matcher(xml);
        while (m.find()) {
            try {
                out.put(decrypt(dec, m.group(1)), decrypt(dec, m.group(2)));
            } catch (Exception ignored) {
                // Skip non-encrypted or malformed entries safely.
            }
        }
        return out;
    }

    /** Replace matching encrypted keys in place and append missing ones before </map>. */
    public static String replaceOrAppendEncrypted(String rawXml, Map<String, String> encryptedChanges) throws IOException {
        Matcher matcher = ENTRY.matcher(rawXml);
        StringBuffer out = new StringBuffer(rawXml.length() + encryptedChanges.size() * 64);
        Set<String> seen = new LinkedHashSet<String>();
        while (matcher.find()) {
            String key = matcher.group(1);
            String value = encryptedChanges.get(key);
            if (value == null) {
                matcher.appendReplacement(out, Matcher.quoteReplacement(matcher.group()));
            } else {
                seen.add(key);
                String entry = matcher.group();
                int start = entry.indexOf('>') + 1;
                int end = entry.lastIndexOf("</string>");
                matcher.appendReplacement(out, Matcher.quoteReplacement(entry.substring(0, start) + value + entry.substring(end)));
            }
        }
        matcher.appendTail(out);
        StringBuilder extra = new StringBuilder();
        for (Map.Entry<String, String> change : encryptedChanges.entrySet()) {
            if (!seen.contains(change.getKey())) {
                extra.append("    <string name=\"").append(change.getKey()).append("\">")
                        .append(change.getValue()).append("</string>\n");
            }
        }
        if (extra.length() > 0) {
            int close = out.lastIndexOf("</map>");
            if (close < 0) throw new IOException("存档 XML 结构缺少 </map>");
            out.insert(close, extra);
        }
        return out.toString();
    }

    /** Encrypt a plaintext (key -> value) map and merge it into rawXml. */
    public static String mergePlainEntries(String rawXml, Map<String, String> plainChanges) throws Exception {
        Cipher enc = newCipher(Cipher.ENCRYPT_MODE);
        Map<String, String> encMap = new LinkedHashMap<String, String>(plainChanges.size() * 4 / 3 + 1);
        for (Map.Entry<String, String> entry : plainChanges.entrySet()) {
            encMap.put(encrypt(enc, entry.getKey()), encrypt(enc, entry.getValue()));
        }
        return replaceOrAppendEncrypted(rawXml, encMap);
    }

    public static String readUtf8(File file) throws IOException {
        if (!file.isFile()) throw new IOException("文件不存在：" + file.getName());
        if (file.length() > MAX_SAVE_BYTES) throw new IOException("存档文件超过 8MB 上限");
        try (InputStream in = new FileInputStream(file)) {
            return readUtf8(in);
        }
    }

    public static String readUtf8(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(8192);
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    public static void writeAtomicUtf8(File target, String content) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("无法创建目录：" + parent);
        }
        File tmp = new File(parent, target.getName() + ".next-tmp");
        Files.write(tmp.toPath(), content.getBytes(StandardCharsets.UTF_8));
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException fallback) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
