The Java Core Code Generator

Note: This code only generates the R6 java code. Older generated models are now maintained by hand.

To run this code, run the class JavaCoreGenerator with 3-4 parameters:      
* 1: fhir version to generate from (e.g. 4.1.0 or 'current'
* 2: project directory to read configuration and templates from - e.g. C:\work\org.hl7.fhir\org.hl7.fhir.core\org.hl7.fhir.core.generator\configuration
* 3: project directory to generate code into - e.g. C:\\work\\org.hl7.fhir\\org.hl7.fhir.core\\org.hl7.fhir.r5.new
* 4: a directory to generate the converters in (note: will need days of work to make them compile)

The generation process depends on the code it generates - do not regenerate the master R6 code until you have tested that it generates correctly.

To test the generation:
* create a new project, copy the existing R6 code into it, and get it compiling
* make sure that project is not in the build path for the generator itself, which depends on the production R6 code 
* run the generation
* refresh etc and make sure that the compiler is happy
* copy the JUnit tests RoundTripTests into the copy project, update the constants, and execute it
* check all the tests pass, and inspect a sampling of the results for consistency 

Configuring the Generation Output

The most common reason to alter the generation is to add additional utility routines/enhanceements to the generated classes. 
To do this, edit on the one of the templates in the configuration directory - xx.java, where xx is the class name (may include
containing class). You may also need to add to the imports in the configuration.ini file. 


Packages the generated model comes from

The core generator's packages are pinned in JavaCoreGenerator. The other model packages come from ig-codegen (the
validator's command, with add-ons-config-r6 as the configuration):
* model.tools: hl7.fhir.uv.tools#1.3.1 (use the version that JavaCoreGenerator uses for the tools extensions)
* model.api: hl7.fhir.uv.api-incubator#current, model.fml: hl7.fhir.uv.mapping-language#current, and
  model.testing: hl7.fhir.uv.testing#current. Pin these once they have releases to pin to


Content to put back by hand after regenerating

Some codes in the committed R6 model aren't in the packages it's generated from, so regenerating drops them (and the
comments in the files that say so). Restore these enumerations from the previous version:
* CompartmentDefinition.CompartmentType: GROUP. CompartmentDefinition50_N needs it to compile
* CompartmentDefinition.ExtendedResourceTypes: 39 more resource types, and the display of STRUCTUREMAP ("StructureMap").
  The convertors' CompartmentDefinition round trips need them
* ImplementationGuide.SPDXLicense: the full SPDX licence list, from spdx.json in org.hl7.fhir.utilities

The first two can go when the committee tasks to fix the R6 source are done.


Building and Running

This module is deliberately not listed in the parent pom's <modules>. It is an internal tool, it
is never published, and it is only ever run by hand, so a plain `mvn install` at the root does not
compile it and CI does not check it - if the R5/utilities API moves under it, you find out here.

To work on it in IntelliJ: Maven tool window -> + -> select org.hl7.fhir.core.generator/pom.xml.
IntelliJ then treats it as its own maven project in the same window and marks src as the source
root (the pom sets <sourceDirectory>src</sourceDirectory> so the configuration/ and
add-ons-config/ template .java fragments are never compiled). Run JavaCoreGenerator with the
arguments described above.

From the command line: mvn -f org.hl7.fhir.core.generator/pom.xml compile. The sibling modules it
depends on have to be in the local repository first, so run mvn install at the root beforehand.

The parent version in this module's pom.xml has to match the version of the root pom. Because this
module isn't in the root pom's <modules>, release version bumps don't update it, so update it by
hand after each release. If it doesn't match, Maven can't resolve the parent pom and every build of
this module fails, including mvn -f org.hl7.fhir.core.generator/pom.xml spotless:apply -P SPOTLESS.
