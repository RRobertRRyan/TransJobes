import unittest
from converter_book import converter_linha, data_validade, lista_codigos, texto, tipo_padrao


class ConverterBookTest(unittest.TestCase):
    def test_texto(self):
        self.assertEqual(texto("  Luva   de\nraspa "), "Luva de raspa")
        for v in (None, float("nan"), "", "NA", "N/A", "Na", " n/a ", "Em elaboração"):
            self.assertIsNone(texto(v), v)

    def test_validade(self):
        self.assertEqual(data_validade("07/05/2029"), "2029-05-07")
        self.assertEqual(data_validade("45951"), "2025-10-21")      # série do Excel em texto
        self.assertEqual(data_validade(45951), "2025-10-21")
        self.assertIsNone(data_validade("36526"))                   # 01/01/2000: marcador, não validade
        self.assertIsNone(data_validade("NA"))
        self.assertIsNone(data_validade("31/02/2027"))
        self.assertIsNone(data_validade(None))

    def test_codigos_multiplos(self):
        self.assertEqual(lista_codigos("15140/34598"), ["15140", "34598"])
        self.assertEqual(lista_codigos("13801 - 21572"), ["13801", "21572"])
        self.assertEqual(lista_codigos("32069 / 26098"), ["32069", "26098"])
        self.assertEqual(lista_codigos("41100/41101/41100"), ["41100", "41101"])
        self.assertEqual(lista_codigos("Em elaboração"), [])
        self.assertEqual(lista_codigos("NA"), [])

    def test_tipo(self):
        self.assertEqual(tipo_padrao("Membros Superiores"), "Membros superiores")
        self.assertEqual(tipo_padrao("Olhos e Face"), "Olhos e face")
        self.assertEqual(tipo_padrao("Respiratória"), "Respiratória")

    def test_linha_sem_ca_nao_tem_validade(self):
        item = converter_linha({"id": 10, "tipo": "Auditiva", "epi": " Espuma ", "ca": "NA",
                                "validadeCa": "36526", "sapFerrovia": "121529", "nomeSap": None})
        self.assertEqual(item["epi"], "Espuma")
        self.assertEqual(item["nomeSap"], "Espuma")
        self.assertFalse(item["exigeCa"])
        self.assertIsNone(item["ca"])
        self.assertIsNone(item["validadeCa"])
        self.assertEqual(item["sapFerrovia"], ["121529"])
        self.assertEqual(item["codigoBarras"], "")

    def test_numero_inteiro_sem_casa_decimal(self):
        self.assertEqual(texto(43580.0), "43580")
        self.assertEqual(lista_codigos(121529.0), ["121529"])

    def test_linha_sem_id_e_descartada(self):
        self.assertIsNone(converter_linha({"id": None, "epi": "X"}))
        self.assertIsNone(converter_linha({"id": 5, "epi": "  "}))


if __name__ == "__main__":
    unittest.main()
