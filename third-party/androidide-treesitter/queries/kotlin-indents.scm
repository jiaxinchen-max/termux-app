; Kotlin scopes for the original AndroidIDE TreeSitterIndentProvider.
[
  (class_body)
  (enum_class_body)
  (function_body)
  (control_structure_body)
  (lambda_literal)
  (value_arguments)
  (function_value_parameters)
  (collection_literal)
] @indent.begin

[")" "]" "}"] @indent.branch @indent.end
(line_comment) @indent.ignore
[(string_literal) (multiline_comment) (ERROR)] @indent.auto
