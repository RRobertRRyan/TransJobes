package br.com.transjobes.epi.security;

import br.com.transjobes.epi.model.Usuario;
import br.com.transjobes.epi.repository.UsuarioRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** Cria o usuário administrador inicial na primeira execução. */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminInitializer implements CommandLineRunner {

    private final UsuarioRepository repo;
    private final PasswordEncoder encoder;

    @Value("${app.admin.nome}") private String nome;
    @Value("${app.admin.email}") private String email;
    @Value("${app.admin.senha}") private String senha;

    @Override
    public void run(String... args) {
        if (repo.findByEmailIgnoreCase(email).isEmpty()) {
            Usuario u = new Usuario();
            u.setNome(nome);
            u.setEmail(email);
            u.setSenhaHash(encoder.encode(senha));
            u.setPerfil(Usuario.Perfil.ADMIN);
            repo.save(u);
            log.info("Usuário administrador criado: {}", email);
        }
    }
}
