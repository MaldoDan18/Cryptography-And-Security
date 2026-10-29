import java.math.BigInteger;
import java.security.SecureRandom;

/**
 * EDUCATIONAL ONLY: tiny classic Diffie-Hellman example.
 * The small parameters below are deliberately insecure and must never be used
 * to protect real messages. The chat app uses X25519 instead.
 */
public class DiffieHellman {
    public static void main(String[] args) {
        BigInteger p = BigInteger.valueOf(23); // public prime (toy example)
        BigInteger g = BigInteger.valueOf(5);  // public generator

        SecureRandom random = new SecureRandom();
        BigInteger a = BigInteger.valueOf(random.nextInt(10) + 1); // Alice private value
        BigInteger b = BigInteger.valueOf(random.nextInt(10) + 1); // Bob private value

        BigInteger A = g.modPow(a, p); // Alice public value
        BigInteger B = g.modPow(b, p); // Bob public value

        BigInteger secretAlice = B.modPow(a, p);
        BigInteger secretBob = A.modPow(b, p);

        System.out.println("=== Educational Diffie-Hellman demo ===");
        System.out.println("Public parameters: p = " + p + ", g = " + g);
        System.out.println("Alice private value (keep secret): a = " + a);
        System.out.println("Alice public value: A = " + A);
        System.out.println("Bob private value (keep secret): b = " + b);
        System.out.println("Bob public value: B = " + B);
        System.out.println("Alice shared secret = " + secretAlice);
        System.out.println("Bob shared secret   = " + secretBob);
        System.out.println("Secrets match: " + secretAlice.equals(secretBob));
        System.out.println("WARNING: toy parameters only; not cryptographically secure.");
    }
}
