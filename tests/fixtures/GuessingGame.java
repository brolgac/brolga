import java.util.Random;
import java.util.Scanner;

/**
 * A number guessing game, playable in a terminal and run as a differential fixture with scripted
 * input. With one argument, a seed, the numbers are repeatable.
 */
public class GuessingGame {
    private static final int LOW = 1;
    private static final int HIGH = 100;
    private static final int GUESSES = 5;

    public static void main(String[] args) {
        Random random = args.length == 0 ? new Random() : new Random(Long.parseLong(args[0]));
        Scanner in = new Scanner(System.in);
        do {
            int secret = LOW + random.nextInt(HIGH - LOW + 1);
            if (!playRound(in, secret)) {
                // End of input ends the program quietly.
                System.out.println();
                return;
            }
        } while (playAgain(in));
        System.out.println("Thanks for playing.");
    }

    /** Plays one round. Returns false when input ends before the round does. */
    private static boolean playRound(Scanner in, int secret) {
        System.out.println();
        System.out.println("I'm thinking of a number between " + LOW + " and " + HIGH + ".");
        System.out.println("You have " + GUESSES + " guesses.");
        int used = 0;
        while (used < GUESSES) {
            System.out.print("Guess " + (used + 1) + " of " + GUESSES + ": ");
            if (!in.hasNextLine()) {
                return false;
            }
            Integer guess = parseGuess(in.nextLine());
            if (guess == null) {
                continue;
            }
            used++;
            if (guess == secret) {
                System.out.println("Correct! You got it in " + used + (used == 1 ? " guess." : " guesses."));
                return true;
            }
            if (used < GUESSES) {
                System.out.println(guess < secret ? "Higher." : "Lower.");
            }
        }
        System.out.println("Out of guesses. The number was " + secret + ".");
        return true;
    }

    /** The guess on a line, or null after telling the player why the line is not one. */
    private static Integer parseGuess(String line) {
        int guess;
        try {
            guess = Integer.parseInt(line.trim());
        } catch (NumberFormatException e) {
            System.out.println("Please enter a whole number.");
            return null;
        }
        if (guess < LOW || guess > HIGH) {
            System.out.println("Please pick a number from " + LOW + " to " + HIGH + ".");
            return null;
        }
        return guess;
    }

    /** Runs the game with a fixed seed, for test runners that cannot pass program arguments. */
    public static class Seeded {
        public static void main(String[] args) {
            GuessingGame.main(new String[] {"2026"});
        }
    }

    /** Asks whether to play again. Only y or Y says yes; end of input says no. */
    private static boolean playAgain(Scanner in) {
        System.out.print("Play again? [y/N] ");
        if (!in.hasNextLine()) {
            System.out.println();
            return false;
        }
        return in.nextLine().trim().equalsIgnoreCase("y");
    }
}
