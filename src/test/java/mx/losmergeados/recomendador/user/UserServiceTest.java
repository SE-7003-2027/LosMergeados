
package mx.losmergeados.recomendador.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private UserService userService;

    private UserRegistrationRequest request;

    @BeforeEach
    void setUp() {
        request = new UserRegistrationRequest(
                "jimmy",
                "jimmy@example.com",
                "mi-password"
        );
    }

    @Test
    void debeRegistrarUsuarioCorrectamente() {
        when(userRepository.findByUsername("jimmy"))
                .thenReturn(Optional.empty());

        when(userRepository.findByEmail("jimmy@example.com"))
                .thenReturn(Optional.empty());

        when(passwordEncoder.encode("mi-password"))
                .thenReturn("hash-de-prueba");

        UserEntity savedEntity = new UserEntity(
                "jimmy",
                "jimmy@example.com",
                "hash-de-prueba"
        );

        when(userRepository.save(any(UserEntity.class)))
                .thenReturn(savedEntity);

        User result = userService.register(request);

        assertThat(result.username()).isEqualTo("jimmy");
        assertThat(result.email()).isEqualTo("jimmy@example.com");
        assertThat(result.id()).isNull();

        verify(passwordEncoder).encode("mi-password");
        verify(userRepository).save(any(UserEntity.class));
    }

    @Test
    void debeRechazarUsernameDuplicado() {
        when(userRepository.findByUsername("jimmy"))
                .thenReturn(Optional.of(
                        new UserEntity(
                                "jimmy",
                                "jimmy@example.com",
                                "hash"
                        )
                ));

        assertThatThrownBy(() -> userService.register(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("El nombre de usuario ya está registrado.");

        verify(userRepository, never()).save(any(UserEntity.class));
        verify(passwordEncoder, never()).encode(any());
    }

    @Test
    void debeRechazarEmailDuplicado() {
        when(userRepository.findByUsername("jimmy"))
                .thenReturn(Optional.empty());

        when(userRepository.findByEmail("jimmy@example.com"))
                .thenReturn(Optional.of(
                        new UserEntity(
                                "otro-usuario",
                                "jimmy@example.com",
                                "hash"
                        )
                ));

        assertThatThrownBy(() -> userService.register(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("El correo electrónico ya está registrado.");

        verify(userRepository, never()).save(any(UserEntity.class));
        verify(passwordEncoder, never()).encode(any());
    }

    @Test
    void debeGuardarLaContraseñaComoHash() {
        when(userRepository.findByUsername("jimmy"))
                .thenReturn(Optional.empty());

        when(userRepository.findByEmail("jimmy@example.com"))
                .thenReturn(Optional.empty());

        when(passwordEncoder.encode("mi-password"))
                .thenReturn("$2a$12$hash-ficticio");

        when(userRepository.save(any(UserEntity.class)))
                .thenAnswer(invocation -> {
                    UserEntity entity = invocation.getArgument(0);

                    assertThat(entity.getPasswordHash())
                            .isEqualTo("$2a$12$hash-ficticio");

                    assertThat(entity.getPasswordHash())
                            .isNotEqualTo("mi-password");

                    return entity;
                });

        userService.register(request);

        verify(passwordEncoder).encode("mi-password");
    }

    private void assertRechazado(
            UserRegistrationRequest invalid,
            String mensaje) {

        assertThatThrownBy(() -> userService.register(invalid))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(mensaje);

        verifyNoInteractions(userRepository, passwordEncoder);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "\t"})
    void debeRechazarUsernameVacioNuloOSoloEspacios(String username) {
        assertRechazado(
                new UserRegistrationRequest(username, "jimmy@example.com", "mi-password"),
                "El nombre de usuario es obligatorio."
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {" jimmy", "jimmy ", " jimmy "})
    void debeRechazarUsernameConEspaciosAlInicioOAlFinal(String username) {
        assertRechazado(
                new UserRegistrationRequest(username, "jimmy@example.com", "mi-password"),
                "El nombre de usuario no puede empezar ni terminar con espacios."
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {2, 31})
    void debeRechazarUsernameFueraDeRango(int length) {
        assertRechazado(
                new UserRegistrationRequest("a".repeat(length), "jimmy@example.com", "mi-password"),
                "El nombre de usuario debe tener entre 3 y 30 caracteres."
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void debeRechazarEmailVacioNuloOSoloEspacios(String email) {
        assertRechazado(
                new UserRegistrationRequest("jimmy", email, "mi-password"),
                "El correo electrónico es obligatorio."
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "jimmyexample.com",
            "jimmy@",
            "@example.com",
            "jimmy@example",
            "jimmy @example.com",
            "jimmy@@example.com"
    })
    void debeRechazarEmailConFormatoInvalido(String email) {
        assertRechazado(
                new UserRegistrationRequest("jimmy", email, "mi-password"),
                "El correo electrónico no tiene un formato válido."
        );
    }

    @Test
    void debeRechazarEmailDemasiadoLargo() {
        String email = "a".repeat(244) + "@example.com"; // 256 caracteres

        assertRechazado(
                new UserRegistrationRequest("jimmy", email, "mi-password"),
                "El correo electrónico no puede tener más de 255 caracteres."
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"        "})
    void debeRechazarPasswordVaciaNulaOSoloEspacios(String password) {
        assertRechazado(
                new UserRegistrationRequest("jimmy", "jimmy@example.com", password),
                "La contraseña es obligatoria."
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {7, 73})
    void debeRechazarPasswordFueraDeRango(int length) {
        assertRechazado(
                new UserRegistrationRequest("jimmy", "jimmy@example.com", "a".repeat(length)),
                "La contraseña debe tener entre 8 y 72 caracteres."
        );
    }

    @Test
    void debeRechazarPasswordDe72CaracteresQueSuperaLos72Bytes() {
        assertRechazado(
                new UserRegistrationRequest("jimmy", "jimmy@example.com", "ñ".repeat(72)),
                "La contraseña debe tener entre 8 y 72 caracteres."
        );
    }

    @Test
    void debeAceptarLimitesYGuardarLosDatosSinNormalizar() {
        String username = "Jim" + "x".repeat(27); // 30 caracteres
        String email = "Jimmy.Mixto@Example.COM";
        String password = "p".repeat(72);

        when(userRepository.findByUsername(username)).thenReturn(Optional.empty());
        when(userRepository.findByEmail(email)).thenReturn(Optional.empty());
        when(passwordEncoder.encode(password)).thenReturn("hash");
        when(userRepository.save(any(UserEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        User result = userService.register(
                new UserRegistrationRequest(username, email, password)
        );

        assertThat(result.username()).isEqualTo(username);
        assertThat(result.email()).isEqualTo(email);
        verify(passwordEncoder).encode(password);
    }

    @Test
    void debeAceptarLimitesInferiores() {
        when(userRepository.findByUsername("abc")).thenReturn(Optional.empty());
        when(userRepository.findByEmail("a@b.co")).thenReturn(Optional.empty());
        when(passwordEncoder.encode("12345678")).thenReturn("hash");
        when(userRepository.save(any(UserEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        User result = userService.register(
                new UserRegistrationRequest("abc", "a@b.co", "12345678")
        );

        assertThat(result.username()).isEqualTo("abc");
    }
}
