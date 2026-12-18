package sh.ocx.gradle;

import java.io.Serializable;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** A plugin-owned copy of the {@code ocx env} report. No path is computed and nothing is merged. */
public interface OcxEnvironment extends Serializable {
    /**
     * The rows of the report, in report order.
     *
     * @return the rows
     */
    List<Entry> getEntries();

    /**
     * The names of the binaries.
     *
     * @return the names
     */
    List<String> getBinaries();

    /**
     * The names of the entrypoints.
     *
     * @return the names
     */
    List<String> getEntrypoints();

    /** One row of the report. */
    interface Entry extends Serializable {
        /**
         * The variable name.
         *
         * @return the key
         */
        String getKey();

        /**
         * The value as the report states it.
         *
         * @return the value
         */
        String getValue();

        /**
         * The kind of the row, as the report states it.
         *
         * @return the kind
         */
        String getKind();

        /**
         * The separator of a path-list row.
         *
         * @return the separator, or null
         */
        @Nullable String getSeparator();

        /**
         * The package the row comes from; absent for project {@code [env]} rows and {@code --env} rows.
         *
         * @return the package, or null
         */
        @Nullable String getPackage();
    }
}
