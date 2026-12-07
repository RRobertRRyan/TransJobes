package br.com.transjobes.epi.dto;

import br.com.transjobes.epi.model.Usuario;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public final class AuthDTO {

    private AuthDTO() {}

    public record LoginRequest(@NotBlank @Email String email, @NotBlank String senha) {}

    public record UsuarioResponse(Long id, String nome, String email, String perfil) {
        public static UsuarioResponse of(Usuario u) {
            return new UsuarioResponse(u.getId(), u.getNome(), u.getEmail(), u.getPerfil().name());
        }
    }

    public record LoginResponse(String token, long expiraEmMinutos, UsuarioResponse usuario) {}
}
