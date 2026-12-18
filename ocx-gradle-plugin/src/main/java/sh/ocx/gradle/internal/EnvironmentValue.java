package sh.ocx.gradle.internal;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import sh.ocx.gradle.OcxEnvironment;
import sh.ocx.sdk.types.BinaryAttribution;
import sh.ocx.sdk.types.EnvEntry;
import sh.ocx.sdk.types.EnvVars;

/**
 * The content-equal, serializable copy of the {@code EnvVars} report. It keeps the rows in report order and the names
 * of the binaries and entrypoints. It holds no path, no merged map and no integrations.
 */
public final class EnvironmentValue implements OcxEnvironment {
    private static final long serialVersionUID = 1L;

    private final List<Entry> entries;
    private final List<String> binaries;
    private final List<String> entrypoints;

    private EnvironmentValue(List<Entry> entries, List<String> binaries, List<String> entrypoints) {
        this.entries = entries;
        this.binaries = binaries;
        this.entrypoints = entrypoints;
    }

    /**
     * Copies the report.
     *
     * @param report the decoded report
     * @return the value
     */
    public static EnvironmentValue fromReport(EnvVars report) {
        List<Entry> entries = new ArrayList<>();
        for (EnvEntry item : report.getItems()) {
            entries.add(
                    new EntryValue(
                            item.getKey(),
                            item.getValue(),
                            item.getKind().getValue(),
                            item.getSeparator(),
                            item.getPackage()));
        }
        return new EnvironmentValue(
                Collections.unmodifiableList(entries),
                names(report.getBinaries()),
                names(report.getEntrypoints()));
    }

    private static List<String> names(List<BinaryAttribution> attributions) {
        List<String> names = new ArrayList<>();
        for (BinaryAttribution attribution : attributions) {
            names.add(attribution.getName());
        }
        return Collections.unmodifiableList(names);
    }

    @Override
    public List<Entry> getEntries() {
        return entries;
    }

    @Override
    public List<String> getBinaries() {
        return binaries;
    }

    @Override
    public List<String> getEntrypoints() {
        return entrypoints;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof EnvironmentValue value
                && value.entries.equals(entries)
                && value.binaries.equals(binaries)
                && value.entrypoints.equals(entrypoints);
    }

    @Override
    public int hashCode() {
        return Objects.hash(entries, binaries, entrypoints);
    }

    @Override
    public String toString() {
        return "EnvironmentValue[" + entries.size() + " rows]";
    }

    /** One row of the report, content-equal. */
    public static final class EntryValue implements Entry {
        private static final long serialVersionUID = 1L;

        private final String key;
        private final String value;
        private final String kind;
        private final @Nullable String separator;
        private final @Nullable String packageName;

        EntryValue(
                String key,
                String value,
                String kind,
                @Nullable String separator,
                @Nullable String packageName) {
            this.key = key;
            this.value = value;
            this.kind = kind;
            this.separator = separator;
            this.packageName = packageName;
        }

        @Override
        public String getKey() {
            return key;
        }

        @Override
        public String getValue() {
            return value;
        }

        @Override
        public String getKind() {
            return kind;
        }

        @Override
        public @Nullable String getSeparator() {
            return separator;
        }

        @Override
        public @Nullable String getPackage() {
            return packageName;
        }

        @Override
        public boolean equals(@Nullable Object other) {
            return other instanceof EntryValue row
                    && row.key.equals(key)
                    && row.value.equals(value)
                    && row.kind.equals(kind)
                    && Objects.equals(row.separator, separator)
                    && Objects.equals(row.packageName, packageName);
        }

        @Override
        public int hashCode() {
            return Objects.hash(key, value, kind, separator, packageName);
        }

        @Override
        public String toString() {
            return "EntryValue[key=" + key + "]";
        }
    }
}
