package ai.complead.examples.bank;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.springframework.stereotype.Component;

@Component
public class BankStore {

    public record Customer(
            String customerNumber,
            UUID customerGuid,
            String fullName,
            String username,
            String passwordHash,
            String status,
            int riskLevelId,
            String screeningReference) {
    }

    public record Transfer(String transferId, String customerNumber, String status) {
    }

    private final SecureRandom random = new SecureRandom();
    private final Map<String, Customer> customersByUsername = new ConcurrentHashMap<>();
    private final Map<String, Customer> customersByNumber = new ConcurrentHashMap<>();
    private final Map<String, String> sessions = new ConcurrentHashMap<>();
    private final Map<String, Transfer> transfers = new ConcurrentHashMap<>();

    public boolean usernameTaken(String username) {
        return customersByUsername.containsKey(username);
    }

    public String newCustomerNumber() {
        while (true) {
            String number = "CUST-%06d".formatted(random.nextInt(1_000_000));
            if (!customersByNumber.containsKey(number)) {
                return number;
            }
        }
    }

    public void addCustomer(Customer customer) {
        customersByUsername.put(customer.username(), customer);
        customersByNumber.put(customer.customerNumber(), customer);
    }

    public Customer findByUsername(String username) {
        return customersByUsername.get(username);
    }

    public Customer findByNumber(String customerNumber) {
        return customersByNumber.get(customerNumber);
    }

    public String openSession(String customerNumber) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = HexFormat.of().formatHex(bytes);
        sessions.put(token, customerNumber);
        return token;
    }

    public Customer customerOfToken(String token) {
        String customerNumber = sessions.get(token);
        if (customerNumber == null) {
            return null;
        }
        return customersByNumber.get(customerNumber);
    }

    public void closeSession(String token) {
        sessions.remove(token);
    }

    public void addTransfer(Transfer transfer) {
        transfers.put(transfer.transferId(), transfer);
    }

    // Stand-in for the bank's own authentication: salted PBKDF2, stored as "salt:hash".
    public String hashPassword(String password) {
        byte[] salt = new byte[16];
        random.nextBytes(salt);
        return HexFormat.of().formatHex(salt) + ":" + HexFormat.of().formatHex(pbkdf2(password, salt));
    }

    public boolean passwordMatches(String password, String stored) {
        String[] parts = stored.split(":");
        byte[] expected = HexFormat.of().parseHex(parts[1]);
        return MessageDigest.isEqual(expected, pbkdf2(password, HexFormat.of().parseHex(parts[0])));
    }

    private byte[] pbkdf2(String password, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 210_000, 256);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
