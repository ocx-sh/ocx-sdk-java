import sh.ocx.sdk.Contract

/** A Kotlin caller. */
object KotlinCaller {
    /** The commands of the contract. */
    fun commandCount(): Int = Contract.commands().size
}
