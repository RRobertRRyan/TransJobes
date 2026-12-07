package br.com.transjobes.epi.model.frota;

/** VEICULO é medido em km (hodômetro); MAQUINA em horas (horímetro). */
public enum TipoVeiculo {
    VEICULO("km"), MAQUINA("h");

    private final String unidade;

    TipoVeiculo(String unidade) { this.unidade = unidade; }

    public String getUnidade() { return unidade; }
}
