package org.hl7.fhir.validation.cli.picocli;

import lombok.extern.slf4j.Slf4j;
import org.hl7.fhir.utilities.FileFormat;
import org.hl7.fhir.validation.cli.Display;
import org.hl7.fhir.validation.cli.picocli.commands.ValidateCommand;
import org.hl7.fhir.validation.cli.picocli.commands.ValidationServiceCommand;
import org.hl7.fhir.validation.cli.picocli.options.*;
import org.hl7.fhir.validation.service.ValidationService;
import org.slf4j.event.Level;
import picocli.CommandLine;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.hl7.fhir.validation.cli.JavaSystemProxyParamSetter.verifyProxySystemProperties;

@Slf4j
public class CLI {

  protected ValidationService myValidationService;

  public CLI(ValidationService validationService) {
    this.myValidationService = validationService;
  }

  public int parseArgsAndExecuteCommand(String[] args) throws IllegalArgumentException{
    Display.displayVersion(log);
    final String[] modifiedArgs = replaceDeprecatedArgs(args);
    ValidateCommand parentCommand = new ValidateCommand();
    parentCommand.setValidationService(myValidationService);

    CommandLine commandLine = new CommandLine(parentCommand);
    for (Map.Entry<String, CommandLine> subcommand : commandLine.getCommandSpec().subcommands().entrySet()) {
      Object subcommandObject = subcommand.getValue().getCommand();
      if (subcommandObject instanceof ValidationServiceCommand validationServiceCommand) {
        validationServiceCommand.setValidationService(myValidationService);
      }
    }

    CommandLine.ParseResult parseResult;
    try {
       parseResult = commandLine.parseArgs(modifiedArgs);
    } catch(CommandLine.PicocliException e) {
      log.error("Unable to parse command line arguments: " + e.getMessage());
      throw new IllegalArgumentException(e);
    }
    String repeated = findRepeatedOptionInGroup(parseResult);
    if (repeated != null) {
      log.error("Unable to parse command line arguments: " + repeated);
      throw new IllegalArgumentException(repeated);
    }

    parentCommand.coordinateFhirSettings();
    verifyProxySystemProperties();

    Display.displaySystemInfo(log);
    try {
      Display.printCliParamsAndInfo(log, modifiedArgs);
    } catch (IOException e) {
      throw new RuntimeException(e);
    }

    checkCharsetAndWarnIfNotUTF8();

    commandLine
      .setOut(new PrintWriter(new CLIToSlf4jLoggerWriter(log, Level.INFO)))
      .setErr(new PrintWriter(new CLIToSlf4jLoggerWriter(log, Level.ERROR)));
    return commandLine.getExecutionStrategy().execute(parseResult);
  }

  /**
   * The options are in groups (@ArgGroup). When an option that takes one value is given a second time, picocli starts
   * a new instance of its group, and only the last instance is used: all the options of the group given before
   * the repeat are lost, without any message. picocli reports a repeated option outside a group as an error, so do the same here.
   *
   * @return a description of the problem, or null if there is none
   */
  // package-private for CLITests
  static String findRepeatedOptionInGroup(CommandLine.ParseResult parseResult) {
    CommandLine.ParseResult current = parseResult;
    String problem = null;
    while (current != null) {
      for (CommandLine.Model.ArgGroupSpec group : current.commandSpec().argGroups()) {
        // all the instances of the group. The repeat of an option starts a new instance for the groups of the options after it too
        List<CommandLine.ParseResult.GroupMatch> matches = new ArrayList<>();
        for (CommandLine.ParseResult.GroupMatchContainer container : current.findMatches(group)) {
          matches.addAll(container.matches());
        }
        if (matches.size() > 1) {
          for (CommandLine.Model.OptionSpec option : group.options()) {
            if (option.isMultiValue()) {
              continue; // one that can be given many times is in every instance it was given in: it isn't the repeat
            }
            int count = 0;
            for (CommandLine.ParseResult.GroupMatch match : matches) {
              if (!match.matchedValues(option).isEmpty()) {
                count++;
              }
            }
            if (count > 1) {
              return "option '" + option.longestName() + "' should be specified only once";
            }
          }
          if (problem == null) {
            problem = "an option is specified more than once (in the group '" + String.valueOf(group.heading()).replace("%n", "").trim() + "', or before its options)";
          }
        }
      }
      current = current.hasSubcommand() ? current.subcommand() : null;
    }
    return problem;
  }

  // package-private for CLITests
  static String[] replaceDeprecatedArgs(String[] args) {
    Map<String, String> argMap = new HashMap<>();
    argMap.put("-install", "install");
    argMap.put("-compare", "compare");
    argMap.put("-compile", "compile");
    argMap.put("-fhirpath", "fhirpath");
    argMap.put("-convert", "convert");
    argMap.put("-to-version", "to-version");
    argMap.put("-crumb-trails", "-verbose");
    argMap.put("-show-message-ids", "-verbose");
    argMap.put("-lang-transform", "lang-transform");
    argMap.put("-lang-regen", "lang-regen");
    argMap.put("-narrative", "narrative");
    argMap.put("-codegen", "codegen");
    argMap.put("-ig-codegen", "ig-codegen");
    argMap.put("-preloadCache", "preloadCache");
    argMap.put("-scan", "scan");
    argMap.put("-snapshot", "snapshot");
    argMap.put("-special", "special");
    argMap.put("-spreadsheet", "spreadsheet");
    argMap.put("-tests", "tests");
    argMap.put("-txTests", "txTests");
    argMap.put("-transform", "transform");
    argMap.put("-aiTests", "aiTests");
    argMap.put("-factory", "factory");
    argMap.put("-server", "server");
    argMap.put("-re-package", "re-package");
    argMap.put("-tx-pack", "re-package");
    argMap.put("-?", "-help");
    argMap.put("/?", "-help");

    // the commands the old mode options became. Once the command line names a command, a
    // later old mode option is an option of that command instead - e.g. 'server 9096 -txTests',
    // where -txTests turns on the server's /txTest endpoints, and is not the txTests command
    Set<String> commands = new HashSet<>();
    for (String v : argMap.values()) {
      if (!v.startsWith("-")) {
        commands.add(v);
      }
    }
    boolean commandSeen = false;
    String[] newArgs = new String[args.length];
    for (int i = 0; i < args.length; i++) {
      String newArg = args[i];
      if (argMap.containsKey(args[i])) {
        final String mapped = argMap.get(args[i]);
        if (!(commandSeen && commands.contains(mapped))) {
          log.warn("The option '{}' is no longer in use. Using '{}' ", args[i], mapped);
          newArg = mapped;
        }
      }
      if (commands.contains(newArg)) {
        commandSeen = true;
      }
      newArgs[i] = newArg;
    }

    newArgs = insertCodeGenIfNecessary(newArgs);
    newArgs = addAdditionalParamsForPreset(newArgs);
    return newArgs;
  }

  /**
   * The FHIR version that a preset (-cda, -ips...) brings with it. A -version on the command line takes its place
   * (-cda -version 5.0 names one version, not two), and so does the same version from an earlier preset. A different
   * version from an earlier preset is added, and reported as -version given twice
   */
  private static void addPresetVersion(List<String> res, String[] args, String version) {
    if (Arrays.asList(args).contains("-version")) {
      return;
    }
    for (int i = 0; i < res.size() - 1; i++) {
      if ("-version".equals(res.get(i)) && version.equals(res.get(i + 1))) {
        return;
      }
    }
    res.add("-version");
    res.add(version);
  }

  private static String[] addAdditionalParamsForPreset(String[] args) {
    List<String> res = new ArrayList<>();
    for (String a : args) {
      if (a.equals("-ips")) {
        addPresetVersion(res, args, "4.0");
        res.add("-ig");
        res.add("hl7.fhir.uv.ips#2.0.1");
        res.add("-profile");
        res.add("http://hl7.org/fhir/uv/ips/StructureDefinition/Bundle-uv-ips");
        res.add("-extension");
        res.add("any");
        res.add("-bundle");
        res.add("Composition:0");
        res.add("http://hl7.org/fhir/uv/ips/StructureDefinition/Composition-uv-ips");
      } else if (a.equals("-ips:au")) {
        addPresetVersion(res, args, "4.0");
        res.add("-ig");
        res.add("hl7.fhir.au.ps#current");
        res.add("-profile");
        res.add("http://hl7.org.au/fhir/ps/StructureDefinition/au-ps-bundle");
        res.add("-extension");
        res.add("any");
        res.add("-bundle");
        res.add("Composition:0");
        res.add("http://hl7.org.au/fhir/ps/StructureDefinition/au-ps-composition");
      } else if (a.startsWith("-ips#")) {
        addPresetVersion(res, args, "4.0");
        res.add("-ig");
        res.add("hl7.fhir.uv.ips#"+a.substring(5));
        res.add("-profile");
        res.add("http://hl7.org/fhir/uv/ips/StructureDefinition/Bundle-uv-ips");
        res.add("-extension");
        res.add("any");
        res.add("-bundle");
        res.add("Composition:0");
        res.add("http://hl7.org/fhir/uv/ips/StructureDefinition/Composition-uv-ips");
      } else if (a.startsWith("-ips$")) {
        addPresetVersion(res, args, "4.0");
        res.add("-ig");
        res.add("hl7.fhir.uv.ips#current$"+a.substring(5));
        res.add("-profile");
        res.add("http://hl7.org/fhir/uv/ips/StructureDefinition/Bundle-uv-ips");
        res.add("-extension");
        res.add("any");
        res.add("-bundle");
        res.add("Composition:0");
        res.add("http://hl7.org/fhir/uv/ips/StructureDefinition/Composition-uv-ips");
      } else if (a.equals("-cda")) {
        addPresetVersion(res, args, "5.0");
        res.add("-ig");
        res.add("hl7.cda.uv.core#2.0.3-sd");
      } else if (a.equals("-ccda")) {
        addPresetVersion(res, args, "5.0");
        res.add("-ig");
        res.add("hl7.cda.us.ccda#5.0.0");
      } else if (a.equals("-view-definition")) {
        addPresetVersion(res, args, "5.0");
        res.add("-ig");
        res.add("org.sql-on-fhir.ig#current");
      } else {
        res.add(a);
      }
    }
    String[] r = new String[res.size()];
    for (int i = 0; i < res.size(); i++) {
      r[i] = res.get(i);
    }
    return r;
  }

  /**
   * This is a legacy behavior in which the presence of a -package-name and no explicit use of -re-package results in
   * the execution of the codegen command (unless the codegen or ig-codegen command is already explicitly selected).
   * @param args Command-line args (with deprecated args already replaced with their Picocli versions)
   * @return new args with the codegen option included if necessary
   */
  protected static String[] insertCodeGenIfNecessary(String[] args) {
    boolean hasPackageParam = false;
    boolean hasRePackageParam = false;
    for (String arg : args) {
      if ("-package-name".equals(arg)) {
        hasPackageParam = true;
      }
      if ("re-package".equals(arg)) {
        hasRePackageParam = true;
      }
      if ("codegen".equals(arg) || "ig-codegen".equals(arg)) {
        return args;
      }
    }

    if (hasPackageParam && !hasRePackageParam) {
      log.warn("Detected -package-name parameter use; switching to codegen command");
      String[] argsWithCodeGen = new String[args.length + 1];
      System.arraycopy(args, 0, argsWithCodeGen, 1, args.length);
      argsWithCodeGen[0] = "codegen";
      return argsWithCodeGen;
    }
    return args;
  }



  @SuppressWarnings("checkstyle:systemout")
  private static void checkCharsetAndWarnIfNotUTF8() {
    FileFormat.checkCharsetAndWarnIfNotUTF8(System.out);
  }

}
