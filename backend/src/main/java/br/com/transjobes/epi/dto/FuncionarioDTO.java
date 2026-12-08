package br.com.transjobes.epi.dto;

import br.com.transjobes.epi.model.Funcionario;
import br.com.transjobes.epi.security.Visibilidade;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public final class FuncionarioDTO {

    private FuncionarioDTO() {}

    public record Request(
            @NotBlank @Size(max = 20) String matricula,
            @NotBlank @Size(max = 120) String nome,
            @Pattern(regexp = "^$|\\d{3}\\.?\\d{3}\\.?\\d{3}-?\\d{2}$", message = "CPF inválido") String cpf,
            @NotBlank @Size(max = 80) String cargo,
            @Size(max = 80) String setor,
            @PastOrPresent LocalDate dataAdmissao,
            Boolean ativo,
            @Size(max = 255) String observacoes) {}

    public record Response(
            Long id, String matricula, String nome, String cpf, String cargo, String setor,
            LocalDate dataAdmissao, Boolean ativo, String observacoes,
            long itensRecebidos, BigDecimal custoTotal, LocalDate ultimaRetirada,
            boolean biometriaCadastrada, LocalDateTime biometriaAtualizadaEm) {

        public static Response of(Funcionario f, long itens, BigDecimal custo, LocalDate ultima) {
            return of(f, itens, custo, ultima, null);
        }

        /** @param biometria data do cadastro facial; null = sem biometria */
        public static Response of(Funcionario f, long itens, BigDecimal custo, LocalDate ultima, LocalDateTime biometria) {
            boolean valores = Visibilidade.podeVerValores(); // ENCARREGADO: sem custo e sem observações internas
            return new Response(f.getId(), f.getMatricula(), f.getNome(), cpfVisivel(f.getCpf()), f.getCargo(), f.getSetor(),
                    f.getDataAdmissao(), f.getAtivo(), valores ? f.getObservacoes() : null, itens, valores ? custo : null, ultima,
                    biometria != null, biometria);
        }
    }

    /**
     * LGPD (minimização): CPF completo só para ADMIN e ALMOXARIFE, que cadastram funcionários.
     * Os demais perfis veem "***.***.789-01".
     */
    static String cpfVisivel(String cpf) {
        if (cpf == null || cpf.isBlank()) return cpf;
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        boolean completo = auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN") || a.getAuthority().equals("ROLE_ALMOXARIFE"));
        if (completo) return cpf;
        String dig = cpf.replaceAll("\\D", "");
        return dig.length() == 11 ? "***.***." + dig.substring(6, 9) + "-" + dig.substring(9) : "***";
    }
}
