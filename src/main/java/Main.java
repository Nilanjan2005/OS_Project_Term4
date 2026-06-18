import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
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

    public static void main(String[] args) throws Exception {

        Scanner sc = new Scanner(System.in);

        Path currentDirectory =
                Path.of(System.getProperty("user.dir"))
                        .toAbsolutePath()
                        .normalize();

        while (true) {

            System.out.print("$ ");

            String input = sc.nextLine();

            String[] parts = input.split(" ");

            if (parts.length == 0) {
                continue;
            }

            String command = parts[0];

            if (command.equals("exit")) {
                break;
            }

            else if (command.equals("echo")) {

                if (parts.length > 1) {
                    System.out.println(
                            String.join(" ",
                                    Arrays.copyOfRange(parts, 1, parts.length)));
                } else {
                    System.out.println();
                }
            }

            else if (command.equals("pwd")) {
                System.out.println(currentDirectory);
            }

            else if (command.equals("cd")) {

                if (parts.length < 2) {
                    continue;
                }

                String pathArg = parts[1];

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
            }

            else if (command.equals("type")) {

                if (parts.length < 2) {
                    continue;
                }

                String target = parts[1];

                if (isBuiltin(target)) {

                    System.out.println(target + " is a shell builtin");

                } else {

                    Path executable = findExecutable(target);

                    if (executable != null) {
                        System.out.println(target + " is " + executable);
                    } else {
                        System.out.println(target + ": not found");
                    }
                }
            }

            else {

                Path executable = findExecutable(command);

                if (executable == null) {
                    System.out.println(command + ": not found");
                    continue;
                }

                List<String> processArgs = new ArrayList<>();

                processArgs.add(command);

                for (int i = 1; i < parts.length; i++) {
                    processArgs.add(parts[i]);
                }

                ProcessBuilder pb = new ProcessBuilder(processArgs);

                pb.directory(currentDirectory.toFile());

                Process process = pb.start();

                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(process.getInputStream()))) {

                    String line;

                    while ((line = reader.readLine()) != null) {
                        System.out.println(line);
                    }
                }

                process.waitFor();
            }
        }

        sc.close();
    }
}