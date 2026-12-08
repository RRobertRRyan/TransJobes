package br.com.transjobes.epi.dto;

import br.com.transjobes.epi.model.Usuario;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public final class AuthDTO {

    private AuthDTO() {}

    public record LoginRequest(@NotBlank @Email String email, @NotBlank String senha) {}

    /** @param setor equipe do ENCARREGADO (null nos demais perfis) */
    public record UsuarioResponse(Long id, String nome, String email, String perfil, String setor) {
        public static UsuarioResponse of(Usuario u) {
            return new UsuarioResponse(u.getId(), u.getNome(), u.getEmail(), u.getPerfil().name(), u.getSetor());
        }
    }

    /** Troca da própria senha (cada encarregado define a sua depois do primeiro acesso). */
    public record TrocaSenhaRequest(@NotBlank String senhaAtual,
                                    @NotBlank @jakarta.validation.constraints.Size(min = 10, max = 72,
                                            message = "a nova senha deve ter de 10 a 72 caracteres") String novaSenha) {}

    public record LoginResponse(String token, long expiraEmMinutos, UsuarioResponse usuario) {}
}
