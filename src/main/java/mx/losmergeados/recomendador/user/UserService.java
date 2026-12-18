
package mx.losmergeados.recomendador.user;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/** Registra cuentas y consulta su representación pública a partir del nombre de usuario. */
@Service
public class UserService {

    private static final int USERNAME_MIN_LENGTH = 3;
    private static final int USERNAME_MAX_LENGTH = 30;
    private static final int EMAIL_MAX_LENGTH = 255;
    private static final int PASSWORD_MIN_LENGTH = 8;
    private static final int PASSWORD_MAX_LENGTH = 72;

    /** Formato básico: algo@dominio.ext, sin espacios ni arrobas extra. */
    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public UserService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder) {

        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    /**
     * Registra una cuenta nueva después de validar los datos recibidos.
     *
     * <p>La validación ocurre antes de consultar el repositorio, así que los datos
     * inválidos nunca llegan a la base de datos. Los valores se guardan tal como
     * se recibieron, sin normalizarlos.
     *
     * @param request datos de registro
     * @return usuario registrado, sin la contraseña
     * @throws IllegalArgumentException si los datos son inválidos o el usuario o
     *         correo ya están registrados
     */
    public User register(UserRegistrationRequest request) {

        validate(request);

        if (userRepository.findByUsername(request.username()).isPresent()) {
            throw new IllegalArgumentException(
                    "El nombre de usuario ya está registrado."
            );
        }

        if (userRepository.findByEmail(request.email()).isPresent()) {
            throw new IllegalArgumentException(
                    "El correo electrónico ya está registrado."
            );
        }

        String passwordHash = passwordEncoder.encode(request.password());

        UserEntity userEntity = new UserEntity(
                request.username(),
                request.email(),
                passwordHash
        );

        UserEntity savedUser = userRepository.save(userEntity);

        return new User(
                savedUser.getId(),
                savedUser.getUsername(),
                savedUser.getEmail()
        );
    }

    private static void validate(UserRegistrationRequest request) {
        if (request == null) {
            throw new IllegalArgumentException(
                    "Los datos de registro son obligatorios."
            );
        }

        String username = request.username();

        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException(
                    "El nombre de usuario es obligatorio."
            );
        }

        if (!username.equals(username.strip())) {
            throw new IllegalArgumentException(
                    "El nombre de usuario no puede empezar ni terminar con espacios."
            );
        }

        int usernameLength = length(username);

        if (usernameLength < USERNAME_MIN_LENGTH
                || usernameLength > USERNAME_MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "El nombre de usuario debe tener entre "
                            + USERNAME_MIN_LENGTH + " y "
                            + USERNAME_MAX_LENGTH + " caracteres."
            );
        }

        String email = request.email();

        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException(
                    "El correo electrónico es obligatorio."
            );
        }

        if (length(email) > EMAIL_MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "El correo electrónico no puede tener más de "
                            + EMAIL_MAX_LENGTH + " caracteres."
            );
        }

        if (!EMAIL_PATTERN.matcher(email).matches()) {
            throw new IllegalArgumentException(
                    "El correo electrónico no tiene un formato válido."
            );
        }

        String password = request.password();

        if (password == null || password.isBlank()) {
            throw new IllegalArgumentException(
                    "La contraseña es obligatoria."
            );
        }

        int passwordLength = length(password);

        // BCrypt solo usa los primeros 72 bytes; con caracteres no ASCII
        // 72 caracteres pueden ocupar más bytes, así que se revisan ambos.
        if (passwordLength < PASSWORD_MIN_LENGTH
                || passwordLength > PASSWORD_MAX_LENGTH
                || password.getBytes(StandardCharsets.UTF_8).length
                        > PASSWORD_MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "La contraseña debe tener entre "
                            + PASSWORD_MIN_LENGTH + " y "
                            + PASSWORD_MAX_LENGTH + " caracteres."
            );
        }
    }

    private static int length(String value) {
        return value.codePointCount(0, value.length());
    }

    public User findByUsername(String username) {
        UserEntity user = userRepository.findByUsername(username)
                .orElseThrow(() -> new IllegalArgumentException(
                        "No existe un usuario con ese nombre."
                ));

        return new User(
                user.getId(),
                user.getUsername(),
                user.getEmail()
        );
    }
}
