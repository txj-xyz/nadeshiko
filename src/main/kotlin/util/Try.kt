package util


sealed class Try<out SuccessT, out ErrorT> {
    data class Success<out SuccessT>(val value: SuccessT) : Try<SuccessT, Nothing>()
    data class Error<out ErrorT>(val error: ErrorT) : Try<Nothing, ErrorT>()

    val isSuccess: Boolean = this is Success
    val isError: Boolean = this is Error
}

inline fun <SuccessT, ErrorT> Try<SuccessT, ErrorT>.guard(onError: (ErrorT) -> Nothing): SuccessT {
    return when (this) {
        is Try.Success -> value
        is Try.Error -> onError(error)
    }
}
