import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {

        Scanner sc = new Scanner(System.in);

        while (true) {
            System.out.print("$ ");
            String command = sc.nextLine();

            if (command.equals("exit")) {
                break;

            } else if (command.startsWith("echo ")) {
                System.out.println(command.substring(5));

            } else if (command.startsWith("type ")) {
                String target = command.substring(5);

                if (target.equals("echo") ||
                    target.equals("exit") ||
                    target.equals("type")) {

                    System.out.println(target + " is a shell builtin");
                } else {
                    System.out.println(target + ": not found");
                }

            } else {
                System.out.println(command + ": not found");
            }
        }

        sc.close();
    }
}