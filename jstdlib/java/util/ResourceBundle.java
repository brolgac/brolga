package java.util;

import java.io.IOException;
import java.io.InputStream;
import brolga.internal.Resources;
import brolga.internal.ServiceFactory;
import brolga.internal.Threads;

/**
 * Bundles come from what the compiler fixed at build time: class path {@code .properties} files
 * embedded in the binary, and, for a base name that reaches {@code getBundle} as a constant, the
 * bundle classes the compiler found for that name. The compiler sends such a call to a generated
 * method that passes those classes to {@code __jrtGetBundle}.
 *
 * <p>The lookup follows the steps the {@link Control} documentation gives. Probes settled the
 * rest: a class that is not a bundle, or has no public no-argument constructor, is skipped; a
 * base bundle found for the requested locale yields to the default locale's candidates. Bundles
 * are cached by base name and locale. A cached bundle for the requested locale is returned as it
 * is; inside a search, a cached bundle is reused only when its parent is the bundle this search
 * found next, and is otherwise made again. The {@code ClassLoader} argument is checked for null
 * and otherwise unused, because every class has the one loader.
 */
public abstract class ResourceBundle {
    protected ResourceBundle parent;

    /** Set by {@code getBundle}; null for a bundle made any other way. */
    private Locale locale;
    private String name;
    private Set<String> keySet;

    private static final Object[] NO_CLASSES = new Object[0];

    /** Bundles by base name and locale, with {@link #NONE} where none was found. */
    private static final Map<CacheKey, ResourceBundle> cache = new HashMap<>();

    /**
     * A cache entry's key. Locale equality tells apart locales whose strings coincide, such as
     * the root locale and a locale with only a script.
     */
    private record CacheKey(String baseName, Locale locale) {
    }

    private static final ResourceBundle NONE = new ResourceBundle() {
        @Override
        protected Object handleGetObject(String key) {
            return null;
        }

        @Override
        public Enumeration<String> getKeys() {
            return Collections.emptyEnumeration();
        }
    };

    /**
     * The class bundles the running {@code getBundle} call may create, as {@code ServiceFactory}s.
     * A program whose threads take turns keeps one list per thread in {@link PerThread}, because
     * loading a bundle can switch threads.
     */
    private static Object[] classes = NO_CLASSES;

    private static final class PerThread {
        static final ThreadLocal<Object[]> CLASSES = ThreadLocal.withInitial(() -> NO_CLASSES);
    }

    private static Object[] classes() {
        if (Threads.cooperative()) {
            return PerThread.CLASSES.get();
        }
        return classes;
    }

    private static void setClasses(Object[] found) {
        if (Threads.cooperative()) {
            PerThread.CLASSES.set(found);
        } else {
            classes = found;
        }
    }

    public ResourceBundle() {
    }

    public String getBaseBundleName() {
        return name;
    }

    public Locale getLocale() {
        return locale;
    }

    public final String getString(String key) {
        return (String) getObject(key);
    }

    public final String[] getStringArray(String key) {
        return (String[]) getObject(key);
    }

    /** Looks up the parent chain; a missing key names the class of the chain's last bundle. */
    public final Object getObject(String key) {
        Objects.requireNonNull(key);
        ResourceBundle bundle = this;
        ResourceBundle last;
        do {
            Object value = bundle.handleGetObject(key);
            if (value != null) {
                return value;
            }
            last = bundle;
            bundle = bundle.parent;
        } while (bundle != null);
        String className = last.getClass().getName();
        throw new MissingResourceException(
                "Can't find resource for bundle " + className + ", key " + key, className, key);
    }

    public boolean containsKey(String key) {
        Objects.requireNonNull(key);
        return traverseKeys(key, null);
    }

    private boolean traverseKeys(String sought, Set<String> collected) {
        ResourceBundle current = this;
        while (current != null) {
            Set<String> local = current.handleKeySet();
            if (collected == null) {
                if (local.contains(sought)) {
                    return true;
                }
            } else {
                collected.addAll(local);
            }
            current = current.parent;
        }
        return false;
    }

    public Set<String> keySet() {
        Set<String> keys = new HashSet<>();
        traverseKeys(null, keys);
        return keys;
    }

    /** The keys of {@link #getKeys} whose {@link #handleGetObject} is not null, computed once. */
    protected Set<String> handleKeySet() {
        if (keySet == null) {
            Set<String> keys = new HashSet<>();
            for (Enumeration<String> e = getKeys(); e.hasMoreElements();) {
                String key = e.nextElement();
                if (handleGetObject(key) != null) {
                    keys.add(key);
                }
            }
            keySet = keys;
        }
        return keySet;
    }

    public abstract Enumeration<String> getKeys();

    protected abstract Object handleGetObject(String key);

    protected void setParent(ResourceBundle parent) {
        this.parent = parent;
    }

    public static ResourceBundle getBundle(String baseName) {
        return find(baseName, Locale.getDefault(), Control.DEFAULT, NO_CLASSES);
    }

    public static ResourceBundle getBundle(String baseName, Locale locale) {
        return find(baseName, locale, Control.DEFAULT, NO_CLASSES);
    }

    public static ResourceBundle getBundle(String baseName, Locale locale, ClassLoader loader) {
        Objects.requireNonNull(loader);
        return find(baseName, locale, Control.DEFAULT, NO_CLASSES);
    }

    public static ResourceBundle getBundle(String baseName, Control control) {
        return find(baseName, Locale.getDefault(), control, NO_CLASSES);
    }

    public static ResourceBundle getBundle(String baseName, Locale locale, Control control) {
        return find(baseName, locale, control, NO_CLASSES);
    }

    public static ResourceBundle getBundle(String baseName, Locale locale, ClassLoader loader,
            Control control) {
        Objects.requireNonNull(loader);
        return find(baseName, locale, control, NO_CLASSES);
    }

    /** {@code getBundle(baseName)} with the bundle classes the compiler found for the name. */
    public static ResourceBundle __jrtGetBundle(String baseName, Object[] found) {
        return find(baseName, Locale.getDefault(), Control.DEFAULT, found);
    }

    public static ResourceBundle __jrtGetBundle(String baseName, Locale locale, Object[] found) {
        return find(baseName, locale, Control.DEFAULT, found);
    }

    public static ResourceBundle __jrtGetBundle(String baseName, Locale locale, ClassLoader loader,
            Object[] found) {
        Objects.requireNonNull(loader);
        return find(baseName, locale, Control.DEFAULT, found);
    }

    public static ResourceBundle __jrtGetBundle(String baseName, Control control, Object[] found) {
        return find(baseName, Locale.getDefault(), control, found);
    }

    public static ResourceBundle __jrtGetBundle(String baseName, Locale locale, Control control,
            Object[] found) {
        return find(baseName, locale, control, found);
    }

    public static ResourceBundle __jrtGetBundle(String baseName, Locale locale, ClassLoader loader,
            Control control, Object[] found) {
        Objects.requireNonNull(loader);
        return find(baseName, locale, control, found);
    }

    public static void clearCache() {
        cache.clear();
    }

    public static void clearCache(ClassLoader loader) {
        Objects.requireNonNull(loader);
        cache.clear();
    }

    private static ResourceBundle find(String baseName, Locale locale, Control control,
            Object[] found) {
        Objects.requireNonNull(baseName);
        Objects.requireNonNull(locale);
        Objects.requireNonNull(control);
        // Step 1: a bundle cached for the requested locale is returned with no call on the
        // control (LibBundleProbe, "one fr_FR").
        ResourceBundle cached = cache.get(key(baseName, locale));
        if (cached != null && cached != NONE) {
            return cached;
        }
        Object[] outer = classes();
        setClasses(found);
        try {
            ResourceBundle base = null;
            // The fallback ends only with null: a locale may come back (LibBundleProbe, "cycle").
            for (Locale target = locale; target != null;
                    target = control.getFallbackLocale(baseName, target)) {
                // Step 3, for the requested locale and again for each fallback.
                List<Locale> candidates = control.getCandidateLocales(baseName, target);
                if (candidates == null || candidates.isEmpty()) {
                    throw new IllegalArgumentException("Invalid Control: getCandidateLocales");
                }
                // Step 4; chain also links the parents, which is step 7.
                ResourceBundle bundle = chain(baseName, candidates, control);
                if (bundle != null) {
                    // Step 5: any bundle but the base one ends the search, and so does the base
                    // bundle when the root locale was the only candidate. Otherwise it is held.
                    if (!Locale.ROOT.equals(bundle.locale) || candidates.size() == 1) {
                        return bundle;
                    }
                    base = bundle;
                }
                // Step 6 is the loop's next locale.
            }
            if (base != null) {
                return base;
            }
            String className = baseName + "_" + locale;
            throw new MissingResourceException(
                    "Can't find bundle for base name " + baseName + ", locale " + locale, className, "");
        } finally {
            setClasses(outer);
        }
    }

    private static CacheKey key(String baseName, Locale locale) {
        return new CacheKey(baseName, locale);
    }

    /**
     * The first bundle found among {@code candidates}, each found bundle's parent being the next
     * one found. Bundles are loaded in candidate order; the parents are then set from the last
     * candidate back, and a cached bundle with another parent is made again.
     */
    private static ResourceBundle chain(String baseName, List<Locale> candidates, Control control) {
        int n = candidates.size();
        ResourceBundle[] bundles = new ResourceBundle[n];
        boolean[] fresh = new boolean[n];
        for (int i = 0; i < n; i++) {
            CacheKey key = key(baseName, candidates.get(i));
            ResourceBundle bundle = cache.get(key);
            if (bundle == null) {
                bundle = load(baseName, candidates.get(i), control);
                cache.put(key, bundle == null ? NONE : bundle);
                fresh[i] = true;
            }
            bundles[i] = bundle == NONE ? null : bundle;
        }
        ResourceBundle next = null;
        for (int i = n - 1; i >= 0; i--) {
            ResourceBundle bundle = bundles[i];
            if (bundle == null) {
                continue;
            }
            if (!fresh[i] && bundle.parent != next) {
                ResourceBundle again = load(baseName, candidates.get(i), control);
                if (again == null) {
                    cache.put(key(baseName, candidates.get(i)), NONE);
                    continue;
                }
                cache.put(key(baseName, candidates.get(i)), again);
                bundle = again;
                fresh[i] = true;
            }
            if (fresh[i]) {
                bundle.setParent(next);
            }
            next = bundle;
        }
        return next;
    }

    private static ResourceBundle load(String baseName, Locale candidate, Control control) {
        ClassLoader loader = ClassLoader.getSystemClassLoader();
        for (String format : control.getFormats(baseName)) {
            ResourceBundle bundle;
            try {
                bundle = control.newBundle(baseName, candidate, format, loader, false);
            } catch (IllegalAccessException | InstantiationException | IOException e) {
                continue;
            }
            if (bundle != null) {
                bundle.name = baseName;
                bundle.locale = candidate;
                return bundle;
            }
        }
        return null;
    }

    /**
     * How {@code getBundle} finds bundles. Time to live and reloading are never consulted,
     * because a compiled program's bundles cannot change.
     */
    public static class Control {
        public static final List<String> FORMAT_DEFAULT = List.of("java.class", "java.properties");
        public static final List<String> FORMAT_CLASS = List.of("java.class");
        public static final List<String> FORMAT_PROPERTIES = List.of("java.properties");
        public static final long TTL_DONT_CACHE = -1;
        public static final long TTL_NO_EXPIRATION_CONTROL = -2;

        static final Control DEFAULT = new Control(FORMAT_DEFAULT);
        private static final Control CLASS = new Control(FORMAT_CLASS);
        private static final Control PROPERTIES = new Control(FORMAT_PROPERTIES);
        private static final Control NO_FALLBACK_DEFAULT = new NoFallback(FORMAT_DEFAULT);
        private static final Control NO_FALLBACK_CLASS = new NoFallback(FORMAT_CLASS);
        private static final Control NO_FALLBACK_PROPERTIES = new NoFallback(FORMAT_PROPERTIES);

        private final List<String> formats;

        protected Control() {
            this(FORMAT_DEFAULT);
        }

        private Control(List<String> formats) {
            this.formats = formats;
        }

        public static final Control getControl(List<String> formats) {
            return pick(formats, PROPERTIES, CLASS, DEFAULT);
        }

        public static final Control getNoFallbackControl(List<String> formats) {
            return pick(formats, NO_FALLBACK_PROPERTIES, NO_FALLBACK_CLASS, NO_FALLBACK_DEFAULT);
        }

        private static Control pick(List<String> formats, Control properties, Control classes,
                Control both) {
            if (formats.equals(FORMAT_PROPERTIES)) {
                return properties;
            }
            if (formats.equals(FORMAT_CLASS)) {
                return classes;
            }
            if (formats.equals(FORMAT_DEFAULT)) {
                return both;
            }
            throw new IllegalArgumentException();
        }

        public List<String> getFormats(String baseName) {
            Objects.requireNonNull(baseName);
            return formats;
        }

        /**
         * With a script, the steps that keep it come first, then the steps without it. Each
         * pass shortens the variant one {@code _} segment at a time, then tries the country,
         * then neither; the root locale comes last. Chinese and Norwegian follow the documented
         * special cases, checked by probe: a Chinese locale takes its script from the country,
         * and one with a script and no country has the script's country in the steps without
         * a script; {@code no} and {@code nb} alternate at each step;
         * {@code nn} (and {@code no_NO_NY}, which is read as {@code nn_NO}) ends with
         * {@code no_NO_NY}, {@code no_NO}, {@code no}.
         */
        public List<Locale> getCandidateLocales(String baseName, Locale locale) {
            Objects.requireNonNull(baseName);
            String language = locale.getLanguage();
            String script = locale.getScript();
            String country = locale.getCountry();
            String variant = locale.getVariant();
            if (language.equals("no") && country.equals("NO") && variant.equals("NY")) {
                language = "nn";
                variant = "";
            }
            // The country a script implies is used only by the candidates that have no script.
            String plainCountry = country;
            if (language.equals("zh")) {
                if (script.isEmpty()) {
                    script = switch (country) {
                        case "CN", "SG" -> "Hans";
                        case "HK", "MO", "TW" -> "Hant";
                        default -> "";
                    };
                } else if (country.isEmpty()) {
                    plainCountry = switch (script) {
                        case "Hans" -> "CN";
                        case "Hant" -> "TW";
                        default -> "";
                    };
                }
            }
            String[] languages = switch (language) {
                case "no" -> new String[] {"no", "nb"};
                case "nb" -> new String[] {"nb", "no"};
                default -> new String[] {language};
            };
            List<Locale> candidates = new ArrayList<>();
            if (!script.isEmpty()) {
                addSteps(candidates, languages, script, country, variant);
            }
            addSteps(candidates, languages, "", plainCountry, variant);
            if (language.equals("nn")) {
                candidates.add(new Locale("no", "", "NO", "NY"));
                candidates.add(new Locale("no", "", "NO", ""));
                candidates.add(new Locale("no", "", "", ""));
            }
            candidates.add(Locale.ROOT);
            return candidates;
        }

        /**
         * Adds the candidates that keep this script, longest first: the variant and each shorter
         * form of it, the country, and the language. Every step is added for each language.
         */
        private static void addSteps(List<Locale> candidates, String[] languages, String script,
                String country, String variant) {
            // The whole variant, then what stands before each '_' from the right, even if empty.
            for (int end = variant.isEmpty() ? -1 : variant.length(); end >= 0;
                    end = variant.lastIndexOf('_', end - 1)) {
                String shortened = variant.substring(0, end);
                for (String language : languages) {
                    candidates.add(new Locale(language, script, country, shortened));
                }
            }
            if (!country.isEmpty()) {
                for (String language : languages) {
                    candidates.add(new Locale(language, script, country, ""));
                }
            }
            for (String language : languages) {
                if (!language.isEmpty() || !script.isEmpty()) {
                    candidates.add(new Locale(language, script, "", ""));
                }
            }
        }

        public Locale getFallbackLocale(String baseName, Locale locale) {
            Objects.requireNonNull(baseName);
            Locale fallback = Locale.getDefault();
            return locale.equals(fallback) ? null : fallback;
        }

        /**
         * A {@code java.class} bundle is one of the classes the compiler found for the base name;
         * a {@code java.properties} bundle is an embedded resource.
         */
        public ResourceBundle newBundle(String baseName, Locale locale, String format,
                ClassLoader loader, boolean reload)
                throws IllegalAccessException, InstantiationException, IOException {
            Objects.requireNonNull(loader);
            String bundleName = toBundleName(baseName, locale);
            if (format.equals("java.class")) {
                for (Object entry : classes()) {
                    ServiceFactory factory = (ServiceFactory) entry;
                    if (factory.type().getName().equals(bundleName)) {
                        return (ResourceBundle) factory.create();
                    }
                }
                return null;
            }
            if (format.equals("java.properties")) {
                InputStream stream = Resources.open(toResourceName(bundleName, "properties"));
                if (stream == null) {
                    return null;
                }
                try (stream) {
                    return new PropertyResourceBundle(stream);
                }
            }
            throw new IllegalArgumentException("unknown format: " + format);
        }

        public long getTimeToLive(String baseName, Locale locale) {
            Objects.requireNonNull(baseName);
            Objects.requireNonNull(locale);
            return TTL_NO_EXPIRATION_CONTROL;
        }

        public boolean needsReload(String baseName, Locale locale, String format,
                ClassLoader loader, ResourceBundle bundle, long loadTime) {
            Objects.requireNonNull(bundle);
            return false;
        }

        /**
         * {@code baseName_language_script_country_variant}, with an empty script and trailing
         * empty parts left out. With no language, country or variant it is the base name.
         */
        public String toBundleName(String baseName, Locale locale) {
            String[] parts = {locale.getLanguage(), locale.getScript(), locale.getCountry(), locale.getVariant()};
            // A script alone names no bundle.
            if (parts[0].isEmpty() && parts[2].isEmpty() && parts[3].isEmpty()) {
                return baseName;
            }
            int last = parts.length - 1;
            while (parts[last].isEmpty()) {
                last--;
            }
            StringBuilder name = new StringBuilder(Objects.requireNonNull(baseName));
            for (int i = 0; i <= last; i++) {
                // An empty script, the second part, leaves no separator behind.
                if (i != 1 || !parts[i].isEmpty()) {
                    name.append('_').append(parts[i]);
                }
            }
            return name.toString();
        }

        public final String toResourceName(String bundleName, String suffix) {
            return bundleName.replace('.', '/') + '.' + Objects.requireNonNull(suffix);
        }

        private static final class NoFallback extends Control {
            NoFallback(List<String> formats) {
                super(formats);
            }

            @Override
            public Locale getFallbackLocale(String baseName, Locale locale) {
                Objects.requireNonNull(baseName);
                Objects.requireNonNull(locale);
                return null;
            }
        }
    }
}
