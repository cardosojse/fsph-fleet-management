package br.com.gestaofrota.application.imports;

public record ImportIssue(String sheet, int row, String field, String value,
                          String severity, String error, String correction) {
}
