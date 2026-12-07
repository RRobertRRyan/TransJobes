package br.com.transjobes.epi.dto;

import br.com.transjobes.epi.model.Funcionario;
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
            return new Response(f.getId(), f.getMatricula(), f.getNome(), f.getCpf(), f.getCargo(), f.getSetor(),
                    f.getDataAdmissao(), f.getAtivo(), f.getObservacoes(), itens, custo, ultima,
                    biometria != null, biometria);
        }
    }
}
