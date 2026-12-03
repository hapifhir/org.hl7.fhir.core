package org.hl7.fhir.spotbugs;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.bcel.Const;
import org.apache.bcel.classfile.Code;
import org.apache.bcel.classfile.Method;

import edu.umd.cs.findbugs.BugInstance;
import edu.umd.cs.findbugs.BugReporter;
import edu.umd.cs.findbugs.OpcodeStack;
import edu.umd.cs.findbugs.Priorities;
import edu.umd.cs.findbugs.bcel.OpcodeStackDetector;

/**
 * SpotBugs detector that flags calls to Java regex evaluation methods, so that every regular expression in
 * main sources is reviewed. Reviewed calls are suppressed with
 * {@code @SuppressFBWarnings(value = "REGEX_...", justification = "...")}.
 * <p>
 * Two cases get special handling:
 * <ul>
 *   <li>{@code String.split} with a constant argument that the JDK splits without compiling a regex (a single
 *   character that isn't a regex metacharacter, or a backslash followed by a character that isn't a letter or
 *   digit) is not reported.</li>
 *   <li>A {@code Pattern.compile} or {@code Pattern.matches} call in a static initializer whose result is stored
 *   straight into a static field is reported against that field. This lets a field-level
 *   {@code @SuppressFBWarnings} suppress it, which isn't otherwise possible for code in {@code <clinit>}.</li>
 *   <li>A call inside a lambda body is reported against the method that contains the lambda, when that method isn't
 *   overloaded. javac compiles a lambda body to a synthetic {@code lambda$<method>$<n>} method, which a
 *   method-level {@code @SuppressFBWarnings} on the enclosing method doesn't cover.</li>
 * </ul>
 */
public class RegexUsageDetector extends OpcodeStackDetector {

    static final String REGEX_EXPLICIT_PATTERN_USAGE = "REGEX_EXPLICIT_PATTERN_USAGE";
    static final String REGEX_IMPLICIT_STRING_USAGE = "REGEX_IMPLICIT_STRING_USAGE";
    static final String REGEX_UTILS_USAGE = "REGEX_UTILS_USAGE";

    private static final String PATTERN_CLASS = "java/util/regex/Pattern";
    private static final String STRING_CLASS = "java/lang/String";
    private static final String REGEX_UTILS_APACHE = "org/apache/commons/lang3/RegExUtils";
    private static final String REGEX_UTILS_FHIR = "org/hl7/fhir/utilities/regex/RegexUtils";

    private static final String STATIC_INITIALIZER = "<clinit>";
    private static final String SPLIT_REGEX_METACHARACTERS = ".$|()[{^?*+\\";
    private static final Pattern LAMBDA_METHOD_NAME = Pattern.compile("lambda\\$(.+)\\$\\d+");

    private final BugReporter bugReporter;

    /**
     * A Pattern finding in a static initializer, held until the next instruction shows whether the result is
     * stored in a static field.
     */
    private BugInstance pendingStaticInitializerBug;

    public RegexUsageDetector(BugReporter bugReporter) {
        this.bugReporter = bugReporter;
    }

    @Override
    public void sawOpcode(int seen) {
        if (pendingStaticInitializerBug != null) {
            BugInstance pending = pendingStaticInitializerBug;
            pendingStaticInitializerBug = null;
            if (seen == Const.PUTSTATIC && getClassConstantOperand().equals(getClassName())) {
                pending.addField(getDottedClassConstantOperand(), getNameConstantOperand(), getSigConstantOperand(), true);
            }
            bugReporter.reportBug(pending);
        }

        if (seen != Const.INVOKEVIRTUAL && seen != Const.INVOKESTATIC) {
            return;
        }

        String owner = getClassConstantOperand();
        String name = getNameConstantOperand();

        if (PATTERN_CLASS.equals(owner) && ("compile".equals(name) || "matches".equals(name))) {
            BugInstance bug = createBug(REGEX_EXPLICIT_PATTERN_USAGE);
            if (STATIC_INITIALIZER.equals(getMethodName())) {
                pendingStaticInitializerBug = bug;
            } else {
                bugReporter.reportBug(bug);
            }
        } else if (STRING_CLASS.equals(owner)
                && ("matches".equals(name) || "replaceAll".equals(name) || "replaceFirst".equals(name)
                    || ("split".equals(name) && !isFastPathSplit()))) {
            bugReporter.reportBug(createBug(REGEX_IMPLICIT_STRING_USAGE));
        } else if (REGEX_UTILS_APACHE.equals(owner) || REGEX_UTILS_FHIR.equals(owner)) {
            bugReporter.reportBug(createBug(REGEX_UTILS_USAGE));
        }
    }

    @Override
    public void visitAfter(Code obj) {
        if (pendingStaticInitializerBug != null) {
            bugReporter.reportBug(pendingStaticInitializerBug);
            pendingStaticInitializerBug = null;
        }
        super.visitAfter(obj);
    }

    /**
     * Returns true if this {@code String.split} call has a constant regex argument that
     * {@link String#split(String, int)} handles without compiling a {@link java.util.regex.Pattern}.
     */
    private boolean isFastPathSplit() {
        // split(String) has the regex on top of the stack. split(String, int) has the limit on top.
        int regexStackDepth = getSigConstantOperand().startsWith("(Ljava/lang/String;)") ? 0 : 1;
        if (stack.getStackDepth() <= regexStackDepth) {
            return false;
        }
        OpcodeStack.Item regexItem = stack.getStackItem(regexStackDepth);
        Object constant = regexItem.getConstant();
        return constant instanceof String && isFastPathSplitRegex((String) constant);
    }

    /**
     * Mirrors the fast-path condition in {@link String#split(String, int)}.
     */
    static boolean isFastPathSplitRegex(String regex) {
        char ch;
        if (regex.length() == 1) {
            ch = regex.charAt(0);
            if (SPLIT_REGEX_METACHARACTERS.indexOf(ch) != -1) {
                return false;
            }
        } else if (regex.length() == 2 && regex.charAt(0) == '\\') {
            ch = regex.charAt(1);
            if (Character.isLetterOrDigit(ch) && ch < 128) {
                return false;
            }
        } else {
            return false;
        }
        return ch < Character.MIN_HIGH_SURROGATE || ch > Character.MAX_LOW_SURROGATE;
    }

    private BugInstance createBug(String bugType) {
        BugInstance bug = new BugInstance(this, bugType, Priorities.HIGH_PRIORITY);
        Method enclosingMethod = findLambdaEnclosingMethod();
        if (enclosingMethod == null) {
            bug.addClassAndMethod(this);
        } else {
            bug.addClass(this).addMethod(getDottedClassName(), enclosingMethod.getName(), enclosingMethod.getSignature(),
                enclosingMethod.isStatic());
        }
        return bug.addCalledMethod(this).addSourceLine(this, getPC());
    }

    /**
     * If the current method is a synthetic lambda body, returns the method of this class that contains the lambda,
     * or null if there's no such method or more than one method has its name.
     */
    private Method findLambdaEnclosingMethod() {
        if (!getMethod().isSynthetic()) {
            return null;
        }
        Matcher matcher = LAMBDA_METHOD_NAME.matcher(getMethodName());
        if (!matcher.matches()) {
            return null;
        }
        String enclosingName = matcher.group(1);
        Method found = null;
        for (Method candidate : getThisClass().getMethods()) {
            if (enclosingName.equals(candidate.getName()) && !candidate.isSynthetic()) {
                if (found != null) {
                    return null;
                }
                found = candidate;
            }
        }
        return found;
    }
}
