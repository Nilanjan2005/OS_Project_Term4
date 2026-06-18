
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Scanner;

public class Main {

    private static class Job {

        int id;
        Process process;
        String command;
        boolean done;
        int exitCode;

        Job(int id, Process p, String command) {
            this.id = id;
            this.process = p;
            this.command = command;
            this.done = false;
            this.exitCode = -1;
        }
    }

    private static final List<Job> backgroundJobs = new ArrayList<>();
    private static final List<Job> completedJobs = new ArrayList<>();
    private static final PriorityQueue<Integer> freeJobIds = new PriorityQueue<>();
    private static int nextJobId = 1;

    private static boolean isBuiltin(String cmd) {
        return cmd.equals("echo")
                || cmd.equals("exit")
                || cmd.equals("type")
                || cmd.equals("jobs")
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

                if (c == '>' || c == '|' || c == '&') {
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

    private static void flushCompletedJobs() {
        synchronized (completedJobs) {
            if (!completedJobs.isEmpty()) {
                int maxId = 0;
                int secondMaxId = 0;
                for (Job jb : backgroundJobs) {
                    if (jb.id > maxId) {
                        secondMaxId = maxId;
                        maxId = jb.id;
                    } else if (jb.id > secondMaxId) {
                        secondMaxId = jb.id;
                    }
                }
                for (Job job : new ArrayList<>(completedJobs)) {
                    String marker = (job.id == maxId) ? "+" : (job.id == secondMaxId ? "-" : " ");
                    System.out.println("[" + job.id + "]" + marker + "  Done                 " + job.command);
                    completedJobs.remove(job);
                    backgroundJobs.remove(job);
                    synchronized (freeJobIds) {
                        freeJobIds.add(job.id);
                    }
                }
            }
        }
    }

    public static void main(String[] args) throws Exception {

        Scanner sc = new Scanner(System.in);

        Path currentDirectory
                = Path.of(System.getProperty("user.dir"))
                        .toAbsolutePath()
                        .normalize();

        while (true) {

            flushCompletedJobs();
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

            // background job detection: trailing '&'
            boolean background = false;
            if (!commandParts.isEmpty() && commandParts.get(commandParts.size() - 1).equals("&")) {
                background = true;
                commandParts.remove(commandParts.size() - 1);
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
            } else if (command.equals("jobs")) {
                // List background jobs, showing Done for completed jobs then reap them
                int maxId = 0;
                int secondMaxId = 0;
                for (Job jb : backgroundJobs) {
                    if (jb.id > maxId) {
                        secondMaxId = maxId;
                        maxId = jb.id;
                    } else if (jb.id > secondMaxId) {
                        secondMaxId = jb.id;
                    }
                }
                for (Job j : new ArrayList<>(backgroundJobs)) {
                    String marker = (j.id == maxId) ? "+" : (j.id == secondMaxId ? "-" : " ");
                    if (!j.done && j.process.isAlive()) {
                        String line = "[" + j.id + "]" + marker + "  Running                 " + j.command + " &";
                        System.out.println(line);
                    } else if (j.done) {
                        String line = "[" + j.id + "]" + marker + "  Done                 " + j.command;
                        System.out.println(line);
                        backgroundJobs.remove(j);
                        synchronized (completedJobs) {
                            completedJobs.remove(j);
                        }
                        synchronized (freeJobIds) {
                            freeJobIds.add(j.id);
                        }
                    } else {
                        // process not alive but not marked done: treat as done
                        String line = "[" + j.id + "]" + marker + "  Done                 " + j.command;
                        System.out.println(line);
                        backgroundJobs.remove(j);
                        synchronized (completedJobs) {
                            completedJobs.remove(j);
                        }
                        synchronized (freeJobIds) {
                            freeJobIds.add(j.id);
                        }
                    }
                }

            } else {
                // Support pipelines by splitting on '|'
                List<List<String>> segments = new ArrayList<>();
                List<String> cur = new ArrayList<>();
                for (String t : commandParts) {
                    if (t.equals("|")) {
                        if (!cur.isEmpty()) {
                            segments.add(cur);
                            cur = new ArrayList<>();
                        }
                    } else {
                        cur.add(t);
                    }
                }

                if (!cur.isEmpty()) {
                    segments.add(cur);
                }

                if (segments.isEmpty()) {
                    continue;
                }

                byte[] inputData = null;
                Process previousProcess = null;
                List<Thread> streamThreads = new ArrayList<>();
                List<Process> processList = new ArrayList<>();
                boolean pipelineError = false;

                for (int si = 0; si < segments.size(); si++) {
                    List<String> seg = segments.get(si);
                    if (seg.isEmpty()) {
                        continue;
                    }

                    String segCmd = seg.get(0);
                    boolean isLast = (si == segments.size() - 1);

                    if (isBuiltin(segCmd)) {
                        String builtOut = "";

                        if (segCmd.equals("echo")) {
                            if (seg.size() > 1) {
                                builtOut = String.join(" ", seg.subList(1, seg.size()));
                            }
                        } else if (segCmd.equals("pwd")) {
                            builtOut = currentDirectory.toString();
                        } else if (segCmd.equals("type")) {
                            if (seg.size() > 1) {
                                String target = seg.get(1);
                                if (isBuiltin(target)) {
                                    builtOut = target + " is a shell builtin";
                                } else {
                                    Path exe = findExecutable(target);
                                    if (exe != null) {
                                        builtOut = target + " is " + exe;
                                    } else {
                                        builtOut = target + ": not found";
                                    }
                                }
                            }
                        } else if (segCmd.equals("cd")) {
                            if (seg.size() > 1) {
                                String pathArg = seg.get(1);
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
                                if (Files.exists(targetDir) && Files.isDirectory(targetDir)) {
                                    currentDirectory = targetDir;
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
                            }
                        } else if (segCmd.equals("jobs")) {
                            StringBuilder sb = new StringBuilder();
                            int maxId = 0;
                            int secondMaxId = 0;
                            for (Job jb : backgroundJobs) {
                                if (jb.id > maxId) {
                                    secondMaxId = maxId;
                                    maxId = jb.id;
                                } else if (jb.id > secondMaxId) {
                                    secondMaxId = jb.id;
                                }
                            }
                            for (Job j : new ArrayList<>(backgroundJobs)) {
                                String marker = (j.id == maxId) ? "+" : (j.id == secondMaxId ? "-" : " ");
                                if (!j.done && j.process.isAlive()) {
                                    if (sb.length() > 0) {
                                        sb.append(System.lineSeparator());
                                    }
                                    sb.append("[").append(j.id).append("]").append(marker)
                                            .append("  Running                 ")
                                            .append(j.command).append(" &");
                                } else if (j.done) {
                                    if (sb.length() > 0) {
                                        sb.append(System.lineSeparator());
                                    }
                                    sb.append("[").append(j.id).append("]").append(marker)
                                            .append("  Done                 ")
                                            .append(j.command);
                                    backgroundJobs.remove(j);
                                    synchronized (completedJobs) {
                                        completedJobs.remove(j);
                                    }
                                    synchronized (freeJobIds) {
                                        freeJobIds.add(j.id);
                                    }
                                } else {
                                    if (sb.length() > 0) {
                                        sb.append(System.lineSeparator());
                                    }
                                    sb.append("[").append(j.id).append("]").append(marker)
                                            .append("  Done                 ")
                                            .append(j.command);
                                    backgroundJobs.remove(j);
                                    synchronized (completedJobs) {
                                        completedJobs.remove(j);
                                    }
                                    synchronized (freeJobIds) {
                                        freeJobIds.add(j.id);
                                    }
                                }
                            }
                            builtOut = sb.toString();
                        }

                        inputData = builtOut.getBytes();
                        previousProcess = null;

                        if (isLast) {
                            if (outputPath != null) {
                                if (appendOutput) {
                                    appendToFile(outputPath, builtOut);
                                } else {
                                    writeOutput(outputPath, builtOut);
                                }
                            } else {
                                if (!builtOut.isEmpty()) {
                                    System.out.println(builtOut);
                                }
                            }
                        }

                        continue;
                    }

                    Path exec = findExecutable(segCmd);
                    if (exec == null) {
                        System.out.println(segCmd + ": not found");
                        pipelineError = true;
                        break;
                    }

                    ProcessBuilder pb = new ProcessBuilder(seg);
                    pb.directory(currentDirectory.toFile());

                    if (errorPath != null && isLast) {
                        ensureParentDirectories(errorPath);
                        if (appendError) {
                            pb.redirectError(ProcessBuilder.Redirect.appendTo(errorPath.toFile()));
                        } else {
                            pb.redirectError(errorPath.toFile());
                        }
                    } else {
                        pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                    }

                    if (isLast && outputPath != null) {
                        ensureParentDirectories(outputPath);
                        if (appendOutput) {
                            pb.redirectOutput(ProcessBuilder.Redirect.appendTo(outputPath.toFile()));
                        } else {
                            pb.redirectOutput(outputPath.toFile());
                        }
                    }

                    Process p = pb.start();

                    if (background && isLast && segments.size() == 1) {
                        int jobId;
                        synchronized (freeJobIds) {
                            if (!freeJobIds.isEmpty()) {
                                jobId = freeJobIds.poll();
                            } else {
                                jobId = nextJobId++;
                            }
                        }
                        String cmdLine = String.join(" ", seg);
                        Job job = new Job(jobId, p, cmdLine);
                        backgroundJobs.add(job);
                        System.out.println("[" + jobId + "] " + p.pid());

                        Thread t = new Thread(() -> {
                            try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                                String line;
                                while ((line = reader.readLine()) != null) {
                                    System.out.println(line);
                                }
                            } catch (Exception ignored) {
                            }

                            try {
                                p.waitFor();
                                job.done = true;
                                try {
                                    job.exitCode = p.exitValue();
                                } catch (Exception ignored) {
                                }
                                synchronized (completedJobs) {
                                    completedJobs.add(job);
                                }
                            } catch (Exception ignored) {
                            }

                        });

                        t.setDaemon(true);
                        t.start();

                        continue;
                    }

                    processList.add(p);

                    if (previousProcess != null) {
                        Process sourceProcess = previousProcess;
                        Process destProcess = p;
                        Thread connector = new Thread(() -> {
                            try (InputStream source = sourceProcess.getInputStream(); OutputStream dest = destProcess.getOutputStream()) {
                                byte[] buf = new byte[8192];
                                int read;
                                while ((read = source.read(buf)) != -1) {
                                    dest.write(buf, 0, read);
                                    dest.flush();
                                }
                            } catch (Exception ignored) {
                            }
                        });
                        connector.setDaemon(true);
                        connector.start();
                        streamThreads.add(connector);
                    } else if (inputData != null) {
                        try (OutputStream os = p.getOutputStream()) {
                            os.write(inputData);
                        }
                    } else {
                        p.getOutputStream().close();
                    }

                    if (isLast) {
                        if (outputPath == null) {
                            try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                                String line;
                                while ((line = reader.readLine()) != null) {
                                    System.out.println(line);
                                }
                            }
                        }
                    }

                    previousProcess = p;
                    inputData = null;
                }

                if (!pipelineError) {
                    for (Process proc : processList) {
                        proc.waitFor();
                    }
                    for (Thread thread : streamThreads) {
                        try {
                            thread.join();
                        } catch (InterruptedException ignored) {
                        }
                    }
                }
            }
        }

        sc.close();
    }
}
