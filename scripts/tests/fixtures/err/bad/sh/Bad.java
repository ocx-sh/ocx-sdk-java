package sh;

final class Bad {
    String m(Exception e) {
        // e.getMessage() in a comment is fine
        return e.getMessage();
    }

    String n(Exception e) {
        return e
            .getLocalizedMessage ();
    }
}
