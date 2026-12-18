# Findings of the contract wave

No open finding. F-1 to F-5 were fixed in the generator (OCXWT commit b05ea61f1308dcdb3917485475306204a4a1137c);
F-6 is decided: the union arm `EntrySource.Package` keeps its name and the build switches off the Error Prone check
`AvoidCommonTypeNames` (see `agentic/rules/java-library.md`).
