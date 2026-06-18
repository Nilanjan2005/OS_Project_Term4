
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class Main {

    private static boolean isBuiltin(String cmd) {
        return cmd.equals("echo")
                || cmd.equals("exit")
                || cmd.equals("type")
                || cmd.equals("pwd")
                || cmd.equals("cd");
    }

    private static Path findExecutable(String command) {
        String pathEnv = System.getenv("PATH");

        if (pathEnv == null) {
            return null;
        }

        for (String dir : pathEnv.split(File.pathSeparator)) {
            Path candidate = Path.of(dir, command);

            if (Files.exists(candidate)
                    && Files.isRegularFile(candidate)
                    && Files.isExecutable(candidate)) {
                return candidate;
            }
        }

        return null;
    }

    private static List<String> parseCommand(String input) {
        List<String> args = new ArrayList<>();

        StringBuilder current = new StringBuilder();

        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;

        for (int i = 0; i < input.length(); i++) {

            char c = input.charAt(i);

            // Backslash escaping outside quotes
            if (c == '\\' && !inSingleQuotes && !inDoubleQuotes) {
                if (i + 1 < input.length()) {
                    current.append(input.charAt(i + 1));
                    i++;
                }
                continue;
            }

            // Backslash escaping inside double quotes
            if (c == '\\' && inDoubleQuotes) {

                if (i + 1 < input.length()) {

                    char next = input.charAt(i + 1);

                    if (next == '"' || next == '\\') {
                        current.append(next);
                        i++;
                        continue;
                    }

                    // For all other chars, keep the backslash
                    current.append('\\');
                    current.append(next);
                    i++;
                    continue;
                }
            }

            if (c == '\'' && !inDoubleQuotes) {
                inSingleQuotes = !inSingleQuotes;
                continue;
            }

            if (c == '"' && !inSingleQuotes) {
                inDoubleQuotes = !inDoubleQuotes;
                continue;
            }

            if (Character.isWhitespace(c)
                    && !inSingleQuotes
                    && !inDoubleQuotes) {

                if (current.length() > 0) {
                    args.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(c);
            }
        }

        if (current.length() > 0) {
            args.add(current.toString());
        }

        return args;
    }

    private static void writeOutput(Path outputPath, String output) throws Exception {
        Files.writeString(outputPath, output + System.lineSeparator());
    }

    public static void main(String[] args) throws Exception {

        Scanner sc = new Scanner(System.in);

        Path currentDirectory
                = Path.of(System.getProperty("user.dir"))
                        .toAbsolutePath()
                        .normalize();

        while (true) {

            System.out.print("$ ");

            String input = sc.nextLine();

            List<String> parts = parseCommand(input);

            if (parts.isEmpty()) {
                continue;
            }

            Path outputPath = null;

            for (int i = 0; i < parts.size(); i++) {
                if (parts.get(i).equals(">") || parts.get(i).equals("1>")) {
                    if (i + 1 < parts.size()) {
                        outputPath = currentDirectory.resolve(parts.get(i + 1)).normalize();
                    }

                    parts = new ArrayList<>(parts.subList(0, i));
                    break;
                }
            }

            String command = parts.get(0);

            if (command.equals("exit")) {
                break;
            } else if (command.equals("echo")) {

                String output = "";

                if (parts.size() > 1) {
                    output = String.join(" ",
                            parts.subList(1, parts.size()));
                }

                if (outputPath != null) {
                    writeOutput(outputPath, output);
                } else {
                    System.out.println(output);
                }
            } else if (command.equals("pwd")) {

                if (outputPath != null) {
                    writeOutput(outputPath, currentDirectory.toString());
                } else {
                    System.out.println(currentDirectory);
                }
            } else if (command.equals("cd")) {

                if (parts.size() < 2) {
                    continue;
                }

                String pathArg = parts.get(1);

                Path targetDir;

                if (pathArg.equals("~")) {

                    String homeDir = System.getenv("HOME");
                    targetDir = Path.of(homeDir);

                } else if (Path.of(pathArg).isAbsolute()) {

                    targetDir = Path.of(pathArg);

                } else {

                    targetDir = currentDirectory.resolve(pathArg);
                }

                targetDir = targetDir.normalize();

                if (Files.exists(targetDir)
                        && Files.isDirectory(targetDir)) {

                    currentDirectory = targetDir;

                } else {

                    System.out.println(
                            "cd: " + pathArg + ": No such file or directory");
                }
            } else if (command.equals("type")) {

                if (parts.size() < 2) {
                    continue;
                }

                String target = parts.get(1);
                String output;

                if (isBuiltin(target)) {
                    output = target + " is a shell builtin";
                } else {
                    Path executable = findExecutable(target);

                    if (executable != null) {
                        output = target + " is " + executable;
                    } else {
                        output = target + ": not found";
                    }
                }

                if (outputPath != null) {
                    writeOutput(outputPath, output);
                } else {
                    System.out.println(output);
                }
            } else {

                Path executable = findExecutable(command);

                if (executable == null) {
                    System.out.println(command + ": not found");
                    continue;
                }

                List<String> processArgs = new ArrayList<>();

                processArgs.add(command);

                for (int i = 1; i < parts.size(); i++) {
                    processArgs.add(parts.get(i));
                }

                ProcessBuilder pb = new ProcessBuilder(processArgs);

                pb.directory(currentDirectory.toFile());
                pb.redirectError(ProcessBuilder.Redirect.INHERIT);

                if (outputPath != null) {
                    pb.redirectOutput(outputPath.toFile());
                }

                Process process = pb.start();

                if (outputPath == null) {
                    try (BufferedReader reader
                            = new BufferedReader(
                                    new InputStreamReader(process.getInputStream()))) {

                        String line;

                        while ((line = reader.readLine()) != null) {
                            System.out.println(line);
                        }
                    }
                }

                process.waitFor();
            }
        }

        sc.close();
    }
}
