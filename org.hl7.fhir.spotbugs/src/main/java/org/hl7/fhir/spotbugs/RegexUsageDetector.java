package org.hl7.fhir.spotbugs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.bcel.Const;
import org.apache.bcel.classfile.Attribute;
import org.apache.bcel.classfile.BootstrapMethod;
import org.apache.bcel.classfile.BootstrapMethods;
import org.apache.bcel.classfile.Code;
import org.apache.bcel.classfile.Constant;
import org.apache.bcel.classfile.ConstantCP;
import org.apache.bcel.classfile.ConstantFieldref;
import org.apache.bcel.classfile.ConstantInvokeDynamic;
import org.apache.bcel.classfile.ConstantMethodHandle;
import org.apache.bcel.classfile.ConstantNameAndType;
import org.apache.bcel.classfile.ConstantPool;
import org.apache.bcel.classfile.JavaClass;
import org.apache.bcel.classfile.Method;
import org.apache.bcel.generic.INVOKEDYNAMIC;
import org.apache.bcel.generic.InstructionHandle;
import org.apache.bcel.generic.InstructionList;
import org.apache.bcel.generic.PUTSTATIC;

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
 * Method references such as {@code Pattern::compile} are reported too. javac compiles them to an
 * {@code invokedynamic} instruction whose bootstrap arguments hold a handle to the referenced method, with no
 * ordinary call instruction.
 * <p>
 * These cases get special handling:
 * <ul>
 *   <li>{@code String.split} with a constant argument that the JDK splits without compiling a regex (a single
 *   character that isn't a regex metacharacter, or a backslash followed by a character that isn't a letter or
 *   digit) is not reported.</li>
 *   <li>A {@code Pattern.compile} or {@code Pattern.matches} call in a static initializer whose result is stored
 *   straight into a static field is reported against that field. This lets a field-level
 *   {@code @SuppressFBWarnings} suppress it, which isn't otherwise possible for code in {@code <clinit>}. The same
 *   applies to a regex method reference of any kind, and to a lambda, stored straight into a static field.</li>
 *   <li>A call inside a lambda body is reported against the method that contains the lambda, when that method isn't
 *   overloaded. javac compiles a lambda body to a synthetic {@code lambda$<method>$<n>} method, which a
 *   method-level {@code @SuppressFBWarnings} on the enclosing method doesn't cover. A lambda in a constructor
 *   ({@code lambda$new$<n>}) is reported against the constructor, when the class has only one.</li>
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
    private static final String CONSTRUCTOR = "<init>";
    private static final String LAMBDA_IN_CONSTRUCTOR = "new";
    private static final String LAMBDA_IN_STATIC_INITIALIZER_PREFIX = "lambda$static$";
    private static final String SPLIT_REGEX_METACHARACTERS = ".$|()[{^?*+\\";
    private static final Pattern LAMBDA_METHOD_NAME = Pattern.compile("lambda\\$(.+)\\$\\d+");

    private final BugReporter bugReporter;

    /**
     * A Pattern finding in a static initializer, held until the next instruction shows whether the result is
     * stored in a static field.
     */
    private BugInstance pendingStaticInitializerBug;

    /** The class that {@link #staticInitializerLambdaFields} was computed for. */
    private JavaClass staticInitializerLambdaFieldsClass;

    /** Maps the name of each {@code lambda$static$<n>} method to the static field its lambda is stored in. */
    private Map<String, StaticField> staticInitializerLambdaFields;

    /** A method referenced by a method handle constant. */
    private record MethodRef(String owner, String name, String signature, boolean isStatic) {
    }

    private record StaticField(String name, String signature) {
    }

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

        if (seen == Const.INVOKEDYNAMIC) {
            sawInvokeDynamic();
            return;
        }
        if (seen != Const.INVOKEVIRTUAL && seen != Const.INVOKESTATIC) {
            return;
        }

        String owner = getClassConstantOperand();
        String name = getNameConstantOperand();
        String bugType = regexBugType(owner, name);
        if (bugType == null || (STRING_CLASS.equals(owner) && "split".equals(name) && isFastPathSplit())) {
            return;
        }
        BugInstance bug = createBug(bugType, new MethodRef(owner, name, getSigConstantOperand(), seen == Const.INVOKESTATIC));
        report(bug, REGEX_EXPLICIT_PATTERN_USAGE.equals(bugType));
    }

    /**
     * Reports regex methods referenced by an {@code invokedynamic} instruction, which is how javac compiles a method
     * reference such as {@code Pattern::compile}. The regex argument isn't known, so {@code String::split} is always
     * reported.
     */
    private void sawInvokeDynamic() {
        if (!(getConstantRefOperand() instanceof ConstantInvokeDynamic indy)) {
            return;
        }
        for (MethodRef target : methodHandleTargets(getThisClass(), indy)) {
            String bugType = regexBugType(target.owner(), target.name());
            if (bugType != null) {
                report(createBug(bugType, target), true);
            }
        }
    }

    /**
     * Reports a bug, or, if it's in a static initializer and {@code canAttachToStaticField} is true, holds it until
     * the next instruction shows whether the result is stored in a static field.
     */
    private void report(BugInstance bug, boolean canAttachToStaticField) {
        if (canAttachToStaticField && STATIC_INITIALIZER.equals(getMethodName())) {
            pendingStaticInitializerBug = bug;
        } else {
            bugReporter.reportBug(bug);
        }
    }

    /**
     * Returns the bug type for a call to, or reference to, the given method, or null if it isn't a regex method.
     * {@code String.split} is included whatever its argument.
     */
    private static String regexBugType(String owner, String name) {
        if (PATTERN_CLASS.equals(owner) && ("compile".equals(name) || "matches".equals(name))) {
            return REGEX_EXPLICIT_PATTERN_USAGE;
        }
        if (STRING_CLASS.equals(owner) && ("matches".equals(name) || "replaceAll".equals(name)
                || "replaceFirst".equals(name) || "split".equals(name))) {
            return REGEX_IMPLICIT_STRING_USAGE;
        }
        if (REGEX_UTILS_APACHE.equals(owner) || REGEX_UTILS_FHIR.equals(owner)) {
            return REGEX_UTILS_USAGE;
        }
        return null;
    }

    /**
     * Returns the methods referenced by method handles in the bootstrap arguments of an {@code invokedynamic}. For a
     * lambda or method reference, one of these is the lambda body or the referenced method.
     */
    private static List<MethodRef> methodHandleTargets(JavaClass javaClass, ConstantInvokeDynamic indy) {
        List<MethodRef> targets = new ArrayList<>();
        BootstrapMethods bootstrapMethods = bootstrapMethods(javaClass);
        if (bootstrapMethods == null || indy.getBootstrapMethodAttrIndex() >= bootstrapMethods.getLength()) {
            return targets;
        }
        ConstantPool cp = javaClass.getConstantPool();
        BootstrapMethod bootstrapMethod = bootstrapMethods.getBootstrapMethods()[indy.getBootstrapMethodAttrIndex()];
        for (int argumentIndex : bootstrapMethod.getBootstrapArguments()) {
            if (cp.getConstant(argumentIndex) instanceof ConstantMethodHandle handle
                    && cp.getConstant(handle.getReferenceIndex()) instanceof ConstantCP method) {
                ConstantNameAndType nameAndType = cp.getConstant(method.getNameAndTypeIndex(),
                    Const.CONSTANT_NameAndType, ConstantNameAndType.class);
                targets.add(new MethodRef(cp.getConstantString(method.getClassIndex(), Const.CONSTANT_Class),
                    nameAndType.getName(cp), nameAndType.getSignature(cp),
                    handle.getReferenceKind() == Const.REF_invokeStatic));
            }
        }
        return targets;
    }

    private static BootstrapMethods bootstrapMethods(JavaClass javaClass) {
        for (Attribute attribute : javaClass.getAttributes()) {
            if (attribute instanceof BootstrapMethods bootstrapMethods) {
                return bootstrapMethods;
            }
        }
        return null;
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

    private BugInstance createBug(String bugType, MethodRef calledMethod) {
        BugInstance bug = new BugInstance(this, bugType, Priorities.HIGH_PRIORITY);
        Method enclosingMethod = findLambdaEnclosingMethod();
        if (enclosingMethod == null) {
            bug.addClassAndMethod(this);
        } else {
            bug.addClass(this).addMethod(getDottedClassName(), enclosingMethod.getName(), enclosingMethod.getSignature(),
                enclosingMethod.isStatic());
        }
        bug.addCalledMethod(calledMethod.owner().replace('/', '.'), calledMethod.name(), calledMethod.signature(),
                calledMethod.isStatic())
            .addSourceLine(this, getPC());
        StaticField field = findStaticInitializerLambdaField();
        if (field != null) {
            bug.addField(getDottedClassName(), field.name(), field.signature(), true);
        }
        return bug;
    }

    /**
     * If the current method is a synthetic lambda body, returns the method of this class that contains the lambda,
     * or null if there's no such method or more than one method has its name. A lambda in a constructor is named
     * {@code lambda$new$<n>}, so {@code new} stands for the constructor.
     */
    private Method findLambdaEnclosingMethod() {
        if (!getMethod().isSynthetic()) {
            return null;
        }
        Matcher matcher = LAMBDA_METHOD_NAME.matcher(getMethodName());
        if (!matcher.matches()) {
            return null;
        }
        String enclosingName = LAMBDA_IN_CONSTRUCTOR.equals(matcher.group(1)) ? CONSTRUCTOR : matcher.group(1);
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

    /**
     * If the current method is the body of a lambda that the static initializer stores straight into a static field,
     * returns that field.
     */
    private StaticField findStaticInitializerLambdaField() {
        if (!getMethod().isSynthetic() || !getMethodName().startsWith(LAMBDA_IN_STATIC_INITIALIZER_PREFIX)) {
            return null;
        }
        if (staticInitializerLambdaFieldsClass != getThisClass()) {
            staticInitializerLambdaFieldsClass = getThisClass();
            staticInitializerLambdaFields = staticInitializerLambdaFields(getThisClass());
        }
        return staticInitializerLambdaFields.get(getMethodName());
    }

    /**
     * Finds each {@code invokedynamic} in the static initializer that is followed straight away by a store to a
     * static field of the class, and maps the {@code lambda$static$<n>} methods it references to that field.
     */
    private static Map<String, StaticField> staticInitializerLambdaFields(JavaClass javaClass) {
        Map<String, StaticField> fields = new HashMap<>();
        Code code = null;
        for (Method method : javaClass.getMethods()) {
            if (STATIC_INITIALIZER.equals(method.getName())) {
                code = method.getCode();
            }
        }
        if (code == null) {
            return fields;
        }
        ConstantPool cp = javaClass.getConstantPool();
        String className = javaClass.getClassName().replace('.', '/');
        InstructionList instructions = new InstructionList(code.getCode());
        for (InstructionHandle handle = instructions.getStart(); handle != null && handle.getNext() != null;
                handle = handle.getNext()) {
            if (handle.getInstruction() instanceof INVOKEDYNAMIC invoke
                    && handle.getNext().getInstruction() instanceof PUTSTATIC store) {
                Constant indy = cp.getConstant(invoke.getIndex());
                ConstantFieldref fieldRef = cp.getConstant(store.getIndex(), Const.CONSTANT_Fieldref,
                    ConstantFieldref.class);
                if (indy instanceof ConstantInvokeDynamic invokeDynamic
                        && className.equals(cp.getConstantString(fieldRef.getClassIndex(), Const.CONSTANT_Class))) {
                    ConstantNameAndType nameAndType = cp.getConstant(fieldRef.getNameAndTypeIndex(),
                        Const.CONSTANT_NameAndType, ConstantNameAndType.class);
                    StaticField field = new StaticField(nameAndType.getName(cp), nameAndType.getSignature(cp));
                    for (MethodRef target : methodHandleTargets(javaClass, invokeDynamic)) {
                        if (className.equals(target.owner())
                                && target.name().startsWith(LAMBDA_IN_STATIC_INITIALIZER_PREFIX)) {
                            fields.put(target.name(), field);
                        }
                    }
                }
            }
        }
        return fields;
    }
}
