package fxsupport;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;

/** A type-use annotation outside the documented package: the data names it in a signature and never pages it. */
@Target(ElementType.TYPE_USE)
public @interface Nullable {}
