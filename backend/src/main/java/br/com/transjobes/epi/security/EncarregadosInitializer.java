package br.com.transjobes.epi.security;

import br.com.transjobes.epi.model.Usuario;
import br.com.transjobes.epi.repository.UsuarioRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Cria as contas INDIVIDUAIS dos 3 encarregados (perfil ENCARREGADO), cada uma vinculada à sua equipe.
 * <p>
 * Nenhuma senha fica no repositório: cada conta usa a sua variável de ambiente (ENCARREGADO_THIAGO_SENHA,
 * ENCARREGADO_FRANCINEUTO_SENHA, ENCARREGADO_INOCENCIA_SENHA). Sem a variável, a conta não é criada (só um aviso no
 * log). A senha vale só para o PRIMEIRO acesso: depois, cada encarregado troca a sua no menu do usuário.
 * Conta já existente nunca tem senha alterada aqui; só recebe a equipe se ainda não tiver uma.
 */
@Slf4j
@Component
public class EncarregadosInitializer implements CommandLineRunner {

    record Encarregado(String nome, String email, String setor, String senha, String variavel) {}

    private final UsuarioRepository repo;
    private final PasswordEncoder encoder;
    private final Environment env;
    private final List<Encarregado> encarregados;

    public EncarregadosInitializer(UsuarioRepository repo, PasswordEncoder encoder, Environment env,
                                   @Value("${app.encarregados.thiago-senha:}") String thiago,
                                   @Value("${app.encarregados.francineuto-senha:}") String francineuto,
                                   @Value("${app.encarregados.inocencia-senha:}") String inocencia) {
        this.repo = repo;
        this.encoder = encoder;
        this.env = env;
        this.encarregados = List.of(
                new Encarregado("Thiago Castro", "thiago.castro@transjobes.com.br",
                        "Equipe Itiquira - MT (Thiago Castro)", thiago, "ENCARREGADO_THIAGO_SENHA"),
                new Encarregado("Francineuto", "francineuto@transjobes.com.br",
                        "Equipe Itiquira - MT (Francineuto)", francineuto, "ENCARREGADO_FRANCINEUTO_SENHA"),
                new Encarregado("Encarregado Equipe Inocência", "encarregado.inocencia@transjobes.com.br",
                        "Equipe Inocência - MS", inocencia, "ENCARREGADO_INOCENCIA_SENHA"));
    }

    @Override
    @Transactional
    public void run(String... args) {
        boolean dev = env.acceptsProfiles(Profiles.of("dev"));
        for (Encarregado e : encarregados) {
            var existente = repo.findByEmailIgnoreCase(e.email());
            if (existente.isPresent()) {
                Usuario u = existente.get();
                if (u.getPerfil() == Usuario.Perfil.ENCARREGADO && (u.getSetor() == null || u.getSetor().isBlank())) u.setSetor(e.setor());
                continue;
            }
            String problema = problemaSenha(e.senha(), dev);
            if (problema != null) {
                log.warn("Encarregado {} NÃO criado: {} (variável {})", e.email(), problema, e.variavel());
                continue;
            }
            Usuario u = new Usuario();
            u.setNome(e.nome());
            u.setEmail(e.email());
            u.setSetor(e.setor());
            u.setPerfil(Usuario.Perfil.ENCARREGADO);
            u.setSenhaHash(encoder.encode(e.senha()));
            repo.save(u);
            log.info("Encarregado criado: {} · {}", e.email(), e.setor());
        }
    }

    /** Fora do perfil dev: mínimo de 12 caracteres e nunca um valor público de desenvolvimento. */
    static String problemaSenha(String senha, boolean dev) {
        if (senha == null || senha.isBlank()) return "senha inicial não definida";
        if (dev) return null;
        if (ValidadorConfiguracaoSegura.SEGREDOS_PUBLICOS.contains(senha)) return "senha de desenvolvimento não é aceita em produção";
        if (senha.length() < 12) return "a senha inicial deve ter pelo menos 12 caracteres";
        return null;
    }
}
