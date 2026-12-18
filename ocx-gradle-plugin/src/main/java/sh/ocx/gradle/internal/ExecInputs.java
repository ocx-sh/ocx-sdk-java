package sh.ocx.gradle.internal;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** The immutable inputs of one tool run: the executable, its arguments, the child variables and the passed names. */
public final class ExecInputs {
    private final String executable;
    private final List<String> args;
    private final Map<String, String> environment;
    private final Set<String> passEnvironment;

    /**
     * Creates the inputs. The collections are copied; the maps and sets iterate in sorted order.
     *
     * @param executable the executable name
     * @param args the arguments
     * @param environment the child variables
     * @param passEnvironment the names of the daemon variables the child inherits
     */
    public ExecInputs(
            String executable,
            List<String> args,
            Map<String, String> environment,
            Set<String> passEnvironment) {
        this.executable = executable;
        this.args = List.copyOf(args);
        this.environment = Collections.unmodifiableMap(new TreeMap<>(environment));
        this.passEnvironment = Collections.unmodifiableSet(new TreeSet<>(passEnvironment));
    }

    /**
     * The executable name.
     *
     * @return the name
     */
    public String getExecutable() {
        return executable;
    }

    /**
     * The arguments.
     *
     * @return the arguments
     */
    public List<String> getArgs() {
        return args;
    }

    /**
     * The child variables, sorted by name.
     *
     * @return the variables
     */
    public Map<String, String> getEnvironment() {
        return environment;
    }

    /**
     * The names of the daemon variables the child inherits, sorted.
     *
     * @return the names
     */
    public Set<String> getPassEnvironment() {
        return passEnvironment;
    }
}
