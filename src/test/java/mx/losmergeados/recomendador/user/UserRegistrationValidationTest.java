
package mx.losmergeados.recomendador.user;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import mx.losmergeados.recomendador.config.SecurityConfig;

/**
 * Verifica, con el {@link UserService} real y el repositorio simulado, que
 * POST /api/users/register responde 400 con el mensaje en español ante datos
 * inválidos y que esos datos nunca llegan al repositorio.
 *
 * <p>Activa Problem Details como en src/main/resources/application.properties
 * (el application.properties de pruebas no lo hace), para revisar el campo
 * {@code detail} que lee el formulario web.
 */
@WebMvcTest(
        controllers = UserController.class,
        properties = "spring.mvc.problemdetails.enabled=true"
)
@Import({SecurityConfig.class, UserService.class})
class UserRegistrationValidationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private UserRepository userRepository;

    @MockBean
    private CustomUserDetailsService customUserDetailsService;

    @MockBean
    private UserAuthService userAuthService;

    private void expectBadRequest(String body, String detail) throws Exception {
        mockMvc.perform(post("/api/users/register")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(detail));

        verifyNoInteractions(userRepository);
    }

    @Test
    void cuerpoSinCampos_debeRetornar400() throws Exception {
        expectBadRequest("{}", "El nombre de usuario es obligatorio.");
    }

    // Cada columna se inserta tal cual en el JSON: "texto" es una cadena y null es null.
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            null      | "jimmy@example.com" | "mi-password" | El nombre de usuario es obligatorio.
            ""        | "jimmy@example.com" | "mi-password" | El nombre de usuario es obligatorio.
            "   "     | "jimmy@example.com" | "mi-password" | El nombre de usuario es obligatorio.
            " jimmy"  | "jimmy@example.com" | "mi-password" | El nombre de usuario no puede empezar ni terminar con espacios.
            "jimmy"   | null                | "mi-password" | El correo electrónico es obligatorio.
            "jimmy"   | ""                  | "mi-password" | El correo electrónico es obligatorio.
            "jimmy"   | "jimmyexample.com"  | "mi-password" | El correo electrónico no tiene un formato válido.
            "jimmy"   | "jimmy@example.com" | null          | La contraseña es obligatoria.
            "jimmy"   | "jimmy@example.com" | ""            | La contraseña es obligatoria.
            "jimmy"   | "jimmy@example.com" | "1234567"     | La contraseña debe tener entre 8 y 72 caracteres.
            """)
    void datosInvalidos_debenRetornar400ConMensaje(
            String username,
            String email,
            String password,
            String detail) throws Exception {

        String body = String.format(
                "{\"username\": %s, \"email\": %s, \"password\": %s}",
                username, email, password
        );

        expectBadRequest(body, detail);
    }

    @Test
    void registroValido_debeRetornar201() throws Exception {
        when(userRepository.findByUsername(anyString())).thenReturn(Optional.empty());
        when(userRepository.findByEmail(anyString())).thenReturn(Optional.empty());
        when(userRepository.save(any(UserEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        mockMvc.perform(post("/api/users/register")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                            "username": "jimmy",
                            "email": "jimmy@example.com",
                            "password": "mi-password"
                        }
                        """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.username").value("jimmy"))
                .andExpect(jsonPath("$.email").value("jimmy@example.com"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void usuarioDuplicado_debeRetornar400ConMensaje() throws Exception {
        when(userRepository.findByUsername("jimmy"))
                .thenReturn(Optional.of(
                        new UserEntity("jimmy", "otro@example.com", "hash")
                ));

        mockMvc.perform(post("/api/users/register")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                            "username": "jimmy",
                            "email": "jimmy@example.com",
                            "password": "mi-password"
                        }
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail")
                        .value("El nombre de usuario ya está registrado."));
    }
}
