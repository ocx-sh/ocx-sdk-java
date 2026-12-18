package sh;

/** Javadoc: never call e.getMessage() here. */
final class Clean {
    // e.getMessage()
    /* e.getLocalizedMessage()
       spans lines */
    String a = "e.getMessage()";
    char q = '"';
    String b = "esc \" e.getMessage()";
    String c = """
        e.getMessage()
        """;
    String getMessageText() { return "x"; }
    Object d(Clean m) { return m::getMessage; }
}
