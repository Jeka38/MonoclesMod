package eu.siacs.conversations.ui.util;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Environment;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import eu.siacs.conversations.Config;

/**
 * Client icons in the Psi+ format: a folder of PNG files plus a {@code client_icons.txt}
 * mapping ("<icon-name> <comma separated client tokens>"). The iconset shipped in the
 * assets is used as a default; files in Download/Jiddy/client_icons override it and are
 * re-read as soon as they change, so an iconset can be swapped without reinstalling.
 */
public final class ClientIconSet {
    private static final String ASSET_DIRECTORY = "client_icons";
    private static final String MAPPING_FILE = "client_icons.txt";
    private static final String ALIASES_FILE = "icon_aliases.txt";
    private static final String LEGACY_DIRECTORY = "client_icons";
    private static final long CHECK_INTERVAL_MS = 1000L;
    private static final int MAX_ICON_BYTES = 2 * 1024 * 1024;
    private static final int TARGET_ICON_SIZE = 64;
    private static final String FILE_PREFIX = "file:";
    private static final String ASSET_PREFIX = "asset:";

    private static ClientIconSet instance;

    private final Context context;
    private final LruCache<String, Bitmap> bitmapCache = new LruCache<>(256);
    private final List<IconRule> bundledRules = new ArrayList<>();
    private final List<IconRule> externalRules = new ArrayList<>();
    private final Map<String, String> bundledAliases = new HashMap<>();
    private final Map<String, String> externalAliases = new HashMap<>();
    private final Set<String> bundledIcons = new HashSet<>();
    private final Map<String, File> externalIcons = new HashMap<>();
    private String signature;
    private long lastCheck;

    private ClientIconSet(final Context context) {
        this.context = context.getApplicationContext();
        loadBundled();
        this.signature = computeSignature();
        loadExternal();
    }

    public static synchronized ClientIconSet get(final Context context) {
        if (instance == null) {
            instance = new ClientIconSet(context);
        }
        return instance;
    }

    public static File getExternalDirectory(final Context context) {
        final File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        return new File(new File(downloads, "Jiddy"), LEGACY_DIRECTORY);
    }

    private static File getLegacyDirectory(final Context context) {
        return new File(context.getFilesDir(), LEGACY_DIRECTORY);
    }

    /**
     * Checks whether the external iconset changed and reloads it. Cheap enough to call
     * whenever an icon is bound; the directory is only inspected once per second.
     *
     * @return true when the set was reloaded
     */
    public synchronized boolean refreshIfChanged(final boolean force) {
        final long now = SystemClock.elapsedRealtime();
        if (!force && lastCheck != 0 && now - lastCheck < CHECK_INTERVAL_MS) {
            return false;
        }
        lastCheck = now;
        final String current = computeSignature();
        if (!force && current.equals(signature)) {
            return false;
        }
        signature = current;
        bitmapCache.evictAll();
        loadExternal();
        Log.d(Config.LOGTAG, "reloaded client iconset (" + externalIcons.size() + " external icons)");
        return true;
    }

    public synchronized int getIconCount() {
        return bundledIcons.size() + externalIcons.size();
    }

    public synchronized boolean apply(final ImageView imageView, final Collection<String> candidates) {
        if (imageView == null || candidates == null || candidates.isEmpty()) {
            return false;
        }
        refreshIfChanged(false);
        final String key = findIcon(candidates);
        if (key == null) {
            return false;
        }
        final Bitmap bitmap = getBitmap(key);
        if (bitmap == null) {
            return false;
        }
        imageView.setImageBitmap(bitmap);
        return true;
    }

    private void loadBundled() {
        bundledRules.addAll(parseRules(readAsset(MAPPING_FILE)));
        parseAliases(readAsset(ALIASES_FILE), bundledAliases);
        try {
            final String[] files = context.getAssets().list(ASSET_DIRECTORY);
            if (files != null) {
                for (String file : files) {
                    if (file.toLowerCase(Locale.ROOT).endsWith(".png")) {
                        bundledIcons.add(file);
                    }
                }
            }
        } catch (IOException e) {
            Log.w(Config.LOGTAG, "could not list bundled client icons", e);
        }
    }

    private void loadExternal() {
        externalRules.clear();
        externalAliases.clear();
        externalIcons.clear();
        // Load the legacy private folder first; the public Download folder is processed
        // last and therefore wins on equal matches and on files with the same name.
        for (File directory : Arrays.asList(getLegacyDirectory(context), getExternalDirectory(context))) {
            if (!directory.isDirectory()) {
                continue;
            }
            externalRules.addAll(parseRules(readFile(new File(directory, MAPPING_FILE))));
            parseAliases(readFile(new File(directory, ALIASES_FILE)), externalAliases);
            final File[] files = directory.listFiles();
            if (files == null) {
                continue;
            }
            for (File file : files) {
                if (file.isFile() && file.getName().toLowerCase(Locale.ROOT).endsWith(".png")) {
                    externalIcons.put(file.getName(), file);
                }
            }
        }
    }

    private String readAsset(final String name) {
        try (InputStream inputStream = context.getAssets().open(ASSET_DIRECTORY + "/" + name)) {
            return readAll(inputStream);
        } catch (IOException e) {
            return null;
        }
    }

    private static String readFile(final File file) {
        if (!file.isFile()) {
            return null;
        }
        try (InputStream inputStream = new FileInputStream(file)) {
            return readAll(inputStream);
        } catch (IOException e) {
            return null;
        }
    }

    private static String readAll(final InputStream inputStream) throws IOException {
        final StringBuilder builder = new StringBuilder();
        final BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8));
        String line;
        while ((line = reader.readLine()) != null) {
            builder.append(line).append('\n');
        }
        return builder.toString();
    }

    private static List<IconRule> parseRules(final String content) {
        final List<IconRule> rules = new ArrayList<>();
        if (content == null) {
            return rules;
        }
        for (String line : content.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            trimmed = trimmed.replace("\uFEFF", "");
            final String[] parts = trimmed.split("\\s+", 2);
            if (parts.length == 0 || parts[0].isEmpty()) {
                continue;
            }
            final String icon = stripExtension(parts[0]);
            final Set<String> matchers = new HashSet<>();
            if (parts.length == 2) {
                for (String matcher : parts[1].split(",")) {
                    addNormalized(matchers, matcher);
                }
            }
            addNormalized(matchers, icon);
            if (!matchers.isEmpty()) {
                rules.add(new IconRule(icon, matchers));
            }
        }
        return rules;
    }

    private static void parseAliases(final String content, final Map<String, String> aliases) {
        if (content == null) {
            return;
        }
        for (String line : content.split("\\r?\\n")) {
            final String[] parts = line.trim().split("\\s+");
            if (parts.length == 2 && !parts[0].isEmpty() && !parts[1].isEmpty()) {
                aliases.put(parts[0], parts[1]);
            }
        }
    }

    private String findIcon(final Collection<String> rawCandidates) {
        final Set<String> candidates = new HashSet<>();
        for (String candidate : rawCandidates) {
            addNormalized(candidates, candidate);
        }
        if (candidates.isEmpty()) {
            return null;
        }
        IconRule bestRule = null;
        int bestScore = 0;
        // Bundled rules first; external rules may win with the same score, so a user
        // iconset overrides the shipped one without needing different matchers.
        for (IconRule rule : bundledRules) {
            final int score = score(rule, candidates);
            if (score > bestScore) {
                bestScore = score;
                bestRule = rule;
            }
        }
        for (IconRule rule : externalRules) {
            final int score = score(rule, candidates);
            if (score >= bestScore && score > 0) {
                bestScore = score;
                bestRule = rule;
            }
        }
        if (bestRule != null) {
            final String key = iconKey(bestRule.icon);
            if (externalIcons.containsKey(key)) {
                return FILE_PREFIX + externalIcons.get(key).getAbsolutePath();
            }
            if (bundledIcons.contains(key)) {
                return ASSET_PREFIX + key;
            }
            final String rawKey = bestRule.icon + ".png";
            if (externalIcons.containsKey(rawKey)) {
                return FILE_PREFIX + externalIcons.get(rawKey).getAbsolutePath();
            }
            if (bundledIcons.contains(rawKey)) {
                return ASSET_PREFIX + rawKey;
            }
        }
        // Filename fallback: icons dropped into the folder work even without a mapping entry.
        for (String candidate : candidates) {
            for (Map.Entry<String, File> entry : externalIcons.entrySet()) {
                if (candidate.equals(normalize(stripExtension(entry.getKey())))) {
                    return FILE_PREFIX + entry.getValue().getAbsolutePath();
                }
            }
            for (String icon : bundledIcons) {
                if (candidate.equals(normalize(stripExtension(icon)))) {
                    return ASSET_PREFIX + icon;
                }
            }
        }
        return null;
    }

    private String iconKey(final String icon) {
        String key = externalAliases.get(icon);
        if (key == null) {
            key = bundledAliases.get(icon);
        }
        if (key == null) {
            key = icon + ".png";
        }
        return key;
    }

    private static int score(final IconRule rule, final Set<String> candidates) {
        int best = 0;
        for (String matcher : rule.matchers) {
            if (matcher.length() < 3) {
                continue;
            }
            for (String candidate : candidates) {
                final int current;
                if (matcher.equals(candidate)) {
                    current = 1000 + matcher.length();
                } else if (candidate.length() >= 3 && candidate.contains(matcher)) {
                    current = 500 + matcher.length();
                } else if (matcher.length() >= 3 && matcher.contains(candidate) && candidate.length() >= 3) {
                    current = 200 + candidate.length();
                } else {
                    continue;
                }
                if (current > best) {
                    best = current;
                }
            }
        }
        return best;
    }

    private Bitmap getBitmap(final String key) {
        final Bitmap cached = bitmapCache.get(key);
        if (cached != null) {
            return cached;
        }
        final BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        decode(key, options);
        if (options.outWidth <= 0 || options.outHeight <= 0) {
            return null;
        }
        options.inJustDecodeBounds = false;
        options.inSampleSize = calculateSampleSize(options.outWidth, options.outHeight);
        // Icons in the Psi+ set are 16x16 mdpi images; treat them like drawable resources
        // so they keep the same physical size on high-density screens.
        options.inScaled = true;
        options.inDensity = DisplayMetrics.DENSITY_MEDIUM;
        options.inTargetDensity = context.getResources().getDisplayMetrics().densityDpi;
        final Bitmap bitmap = decode(key, options);
        if (bitmap != null) {
            bitmapCache.put(key, bitmap);
        }
        return bitmap;
    }

    private Bitmap decode(final String key, final BitmapFactory.Options options) {
        try {
            if (key.startsWith(FILE_PREFIX)) {
                final File file = new File(key.substring(FILE_PREFIX.length()));
                if (!file.isFile() || file.length() > MAX_ICON_BYTES) {
                    return null;
                }
                return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
            }
            if (key.startsWith(ASSET_PREFIX)) {
                try (InputStream inputStream = context.getAssets().open(ASSET_DIRECTORY + "/" + key.substring(ASSET_PREFIX.length()))) {
                    return BitmapFactory.decodeStream(inputStream, null, options);
                }
            }
        } catch (Exception e) {
            Log.w(Config.LOGTAG, "could not decode client icon " + key, e);
        }
        return null;
    }

    private static int calculateSampleSize(final int width, final int height) {
        int sampleSize = 1;
        int halfWidth = width / 2;
        int halfHeight = height / 2;
        while (halfWidth / sampleSize >= TARGET_ICON_SIZE && halfHeight / sampleSize >= TARGET_ICON_SIZE) {
            sampleSize *= 2;
        }
        return sampleSize;
    }

    private String computeSignature() {
        final StringBuilder builder = new StringBuilder();
        for (File directory : Arrays.asList(getExternalDirectory(context), getLegacyDirectory(context))) {
            builder.append(directory.getAbsolutePath()).append(':').append(directory.lastModified()).append(';');
            final File[] files = directory.listFiles();
            if (files == null) {
                continue;
            }
            final List<File> sorted = new ArrayList<>(Arrays.asList(files));
            Collections.sort(sorted, (left, right) -> left.getName().compareTo(right.getName()));
            for (File file : sorted) {
                builder.append(file.getName()).append(':').append(file.lastModified()).append(':').append(file.length()).append(';');
            }
        }
        return builder.toString();
    }

    private static void addNormalized(final Set<String> target, final String value) {
        final String normalized = normalize(value);
        if (!normalized.isEmpty()) {
            target.add(normalized);
        }
    }

    private static String normalize(final String value) {
        if (value == null) {
            return "";
        }
        final StringBuilder builder = new StringBuilder(value.length());
        final String lower = value.toLowerCase(Locale.ROOT);
        for (int i = 0; i < lower.length(); ++i) {
            final char character = lower.charAt(i);
            if (Character.isLetterOrDigit(character)) {
                builder.append(character);
            }
        }
        return builder.toString();
    }

    private static String stripExtension(final String fileName) {
        final int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }

    private static final class IconRule {
        private final String icon;
        private final Set<String> matchers;

        private IconRule(final String icon, final Set<String> matchers) {
            this.icon = icon;
            this.matchers = matchers;
        }
    }
}
