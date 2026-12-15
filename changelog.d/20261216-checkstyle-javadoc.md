### Build — every public type and method has Javadoc

Checkstyle now fails the build when a public class, record, enum, method or constructor in the application code has no Javadoc (getters, setters and `@Override` methods are exempt, and test code is exempt from this check only). About 140 comments were written for the existing code, each saying what the thing does. No behaviour changes.
