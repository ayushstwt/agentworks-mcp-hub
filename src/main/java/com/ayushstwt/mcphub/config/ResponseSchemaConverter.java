package com.ayushstwt.mcphub.config;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.Iterator;

import com.ayushstwt.mcphub.dto.ApiResponse;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.media.Schema;
import tools.jackson.databind.JavaType;

import org.springframework.stereotype.Component;

/**
 * Marks every field of a response as required in the OpenAPI document, unless {@link JsonInclude}
 * lets it be left out. Whether a field can be null is up to its {@code @Schema} annotation.
 */
@Component
public class ResponseSchemaConverter implements ModelConverter {

	@Override
	public Schema<?> resolve(AnnotatedType type, ModelConverterContext context, Iterator<ModelConverter> chain) {
		if (!chain.hasNext()) {
			return null;
		}
		Schema<?> resolved = chain.next().resolve(type, context, chain);
		JavaType javaType = Json.mapper().constructType(type.getType());
		if (resolved != null && javaType != null && isResponse(javaType.getRawClass())) {
			String ref = resolved.get$ref();
			Schema<?> model = ref == null ? resolved
					: context.getDefinedModels().get(ref.substring(ref.lastIndexOf('/') + 1));
			if (model != null && model.getProperties() != null) {
				addRequired(model, javaType.getRawClass());
			}
		}
		return resolved;
	}

	/** What clients may leave out of a request is decided by its constraints. */
	private static boolean isResponse(Class<?> type) {
		return type.isRecord() && type.getPackage().equals(ApiResponse.class.getPackage())
				&& !type.getName().endsWith("Request");
	}

	private static void addRequired(Schema<?> model, Class<?> type) {
		Arrays.stream(type.getRecordComponents())
			.filter(ResponseSchemaConverter::isAlwaysSent)
			.map(RecordComponent::getName)
			.filter(name -> model.getRequired() == null || !model.getRequired().contains(name))
			.forEach(model::addRequiredItem);
	}

	private static boolean isAlwaysSent(RecordComponent component) {
		JsonInclude include = component.getAccessor().getAnnotation(JsonInclude.class);
		return include == null || include.value() == JsonInclude.Include.ALWAYS;
	}

}
