
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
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

            if (!inSingleQuotes && !inDoubleQuotes) {
                if (c == '1' && i + 2 < input.length() && input.charAt(i + 1) == '>' && input.charAt(i + 2) == '>') {
                    if (current.length() > 0) {
                        args.add(current.toString());
                        current.setLength(0);
                    }
                    args.add("1>>");
                    i += 2;
                    continue;
                }

                if (c == '1' && i + 1 < input.length() && input.charAt(i + 1) == '>') {
                    if (current.length() > 0) {
                        args.add(current.toString());
                        current.setLength(0);
                    }
                    args.add("1>");
                    i++;
                    continue;
                }

                if (c == '2' && i + 2 < input.length() && input.charAt(i + 1) == '>' && input.charAt(i + 2) == '>') {
                    if (current.length() > 0) {
                        args.add(current.toString());
                        current.setLength(0);
                    }
                    args.add("2>>");
                    i += 2;
                    continue;
                }

                if (c == '2' && i + 1 < input.length() && input.charAt(i + 1) == '>') {
                    if (current.length() > 0) {
                        args.add(current.toString());
                        current.setLength(0);
                    }
                    args.add("2>");
                    i++;
                    continue;
                }

                if (c == '>' && i + 1 < input.length() && input.charAt(i + 1) == '>') {
                    if (current.length() > 0) {
                        args.add(current.toString());
                        current.setLength(0);
                    }
                    args.add(">>");
                    i++;
                    continue;
                }

                if (c == '>' || c == '|') {
                    if (current.length() > 0) {
                        args.add(current.toString());
                        current.setLength(0);
                    }

                    args.add(String.valueOf(c));
                    continue;
                }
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

    private static void ensureParentDirectories(Path path) throws Exception {
        Path parent = path.getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }
    }

    private static void writeOutput(Path outputPath, String output) throws Exception {
        ensureParentDirectories(outputPath);
        Files.writeString(outputPath, output + System.lineSeparator());
    }

    private static void touchFile(Path path) throws Exception {
        ensureParentDirectories(path);
        Files.writeString(path, "");
    }

    private static void ensureFileExists(Path path) throws Exception {
        Path parent = path.getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }

        if (!Files.exists(path)) {
            Files.writeString(path, "");
        }
    }

    private static void appendToFile(Path outputPath, String output) throws Exception {
        ensureParentDirectories(outputPath);
        Files.writeString(outputPath, output + System.lineSeparator(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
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
            Path errorPath = null;
            boolean appendOutput = false;
            boolean appendError = false;
            List<String> commandParts = new ArrayList<>();

            for (int i = 0; i < parts.size(); i++) {
                String token = parts.get(i);

                if (token.equals(">") || token.equals("1>")) {
                    if (i + 1 < parts.size()) {
                        outputPath = currentDirectory.resolve(parts.get(i + 1)).normalize();
                        appendOutput = false;
                        i++;
                        continue;
                    }
                }

                if (token.equals(">>") || token.equals("1>>")) {
                    if (i + 1 < parts.size()) {
                        outputPath = currentDirectory.resolve(parts.get(i + 1)).normalize();
                        appendOutput = true;
                        i++;
                        continue;
                    }
                }

                if (token.equals("2>")) {
                    if (i + 1 < parts.size()) {
                        errorPath = currentDirectory.resolve(parts.get(i + 1)).normalize();
                        appendError = false;
                        i++;
                        continue;
                    }
                }

                if (token.equals("2>>")) {
                    if (i + 1 < parts.size()) {
                        errorPath = currentDirectory.resolve(parts.get(i + 1)).normalize();
                        appendError = true;
                        i++;
                        continue;
                    }
                }

                commandParts.add(token);
            }

            if (commandParts.isEmpty()) {
                continue;
            }

            String command = commandParts.get(0);

            if (command.equals("exit")) {
                break;
            } else if (command.equals("echo")) {

                String output = "";

                if (commandParts.size() > 1) {
                    output = String.join(" ",
                            commandParts.subList(1, commandParts.size()));
                }

                if (outputPath != null) {
                    if (appendOutput) {
                        appendToFile(outputPath, output);
                    } else {
                        writeOutput(outputPath, output);
                    }
                } else {
                    System.out.println(output);
                }

                if (errorPath != null) {
                    if (appendError) {
                        ensureFileExists(errorPath);
                    } else {
                        touchFile(errorPath);
                    }
                }
            } else if (command.equals("pwd")) {

                if (outputPath != null) {
                    if (appendOutput) {
                        appendToFile(outputPath, currentDirectory.toString());
                    } else {
                        writeOutput(outputPath, currentDirectory.toString());
                    }
                } else {
                    System.out.println(currentDirectory);
                }

                if (errorPath != null) {
                    if (appendError) {
                        ensureFileExists(errorPath);
                    } else {
                        touchFile(errorPath);
                    }
                }
            } else if (command.equals("cd")) {

                if (commandParts.size() < 2) {
                    continue;
                }

                String pathArg = commandParts.get(1);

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

                    if (errorPath != null) {
                        if (appendError) {
                            ensureFileExists(errorPath);
                        } else {
                            touchFile(errorPath);
                        }
                    }

                } else {
                    String error = "cd: " + pathArg + ": No such file or directory";
                    if (errorPath != null) {
                        if (appendError) {
                            appendToFile(errorPath, error);
                        } else {
                            writeOutput(errorPath, error);
                        }
                    } else {
                        System.err.println(error);
                    }
                }
            } else if (command.equals("type")) {

                if (commandParts.size() < 2) {
                    continue;
                }

                String target = commandParts.get(1);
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
                    if (appendOutput) {
                        appendToFile(outputPath, output);
                    } else {
                        writeOutput(outputPath, output);
                    }
                } else {
                    System.out.println(output);
                }

                if (errorPath != null) {
                    if (appendError) {
                        ensureFileExists(errorPath);
                    } else {
                        touchFile(errorPath);
                    }
                }
            } else {

                Path executable = findExecutable(command);

                if (executable == null) {
                    System.out.println(command + ": not found");
                    continue;
                }

                List<String> processArgs = new ArrayList<>();

                processArgs.add(command);

                for (int i = 1; i < commandParts.size(); i++) {
                    processArgs.add(commandParts.get(i));
                }

                ProcessBuilder pb = new ProcessBuilder(processArgs);

                pb.directory(currentDirectory.toFile());

                if (errorPath != null) {
                    ensureParentDirectories(errorPath);
                    if (appendError) {
                        pb.redirectError(ProcessBuilder.Redirect.appendTo(errorPath.toFile()));
                    } else {
                        pb.redirectError(errorPath.toFile());
                    }
                } else {
                    pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                }

                if (outputPath != null) {
                    ensureParentDirectories(outputPath);
                    if (appendOutput) {
                        pb.redirectOutput(ProcessBuilder.Redirect.appendTo(outputPath.toFile()));
                    } else {
                        pb.redirectOutput(outputPath.toFile());
                    }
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
