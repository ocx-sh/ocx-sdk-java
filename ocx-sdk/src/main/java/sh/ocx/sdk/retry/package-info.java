/**
 * Retry of a failed {@code ocx} call by the rules of the SDK family: only an error the wire marks retryable, never a
 * mutating command by default, never a child run through exec.
 */
@org.jspecify.annotations.NullMarked
package sh.ocx.sdk.retry;
