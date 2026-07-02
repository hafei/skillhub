package com.iflytek.skillhub.service;

import com.iflytek.skillhub.domain.label.LabelTranslation;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;

@Service
public class LabelLocalizationService {

    public String resolveDisplayName(String slug, List<LabelTranslation> translations) {
        return resolveDisplayName(slug, translations, null);
    }

    public String resolveDisplayName(String slug, List<LabelTranslation> translations, String lang) {
        Map<String, String> values = translations.stream()
                .collect(java.util.stream.Collectors.toMap(
                        translation -> normalizeLocale(translation.getLocale()),
                        LabelTranslation::getDisplayName,
                        (left, right) -> left
                ));
        java.util.List<String> candidates = new java.util.ArrayList<>();
        if (lang != null && !lang.isBlank()) {
            candidates.add(normalizeLocale(lang));
            if (lang.contains("-") || lang.contains("_")) {
                String baseLang = lang.split("[-_]")[0];
                candidates.add(normalizeLocale(baseLang));
            }
        }
        Locale locale = LocaleContextHolder.getLocale();
        candidates.add(normalizeLocale(locale.toLanguageTag()));
        candidates.add(normalizeLocale(locale.getLanguage()));
        candidates.add("en");

        return candidates.stream()
                .map(values::get)
                .filter(Objects::nonNull)
                .filter(value -> !value.isBlank())
                .findFirst()
                .orElse(slug);
    }

    private String normalizeLocale(String value) {
        if (value == null) {
            return "";
        }
        return value.trim().replace('_', '-').toLowerCase(Locale.ROOT);
    }
}
